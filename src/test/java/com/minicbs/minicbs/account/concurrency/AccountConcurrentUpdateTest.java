package com.minicbs.minicbs.account.concurrency;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minicbs.minicbs.account.entity.Account;
import com.minicbs.minicbs.account.repository.AccountRepository;
import com.minicbs.minicbs.account.repository.LedgerAccountRepository;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PreUpdateEvent;
import org.hibernate.event.spi.PreUpdateEventListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountConcurrentUpdateTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    private Long customerId;
    private Long accountId;

    @BeforeEach
    void createCustomerAndSuspendedAccount() throws Exception {
        Customer customer = new Customer();
        customer.setFirstName("Concurrent");
        customer.setLastName("Account");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(Instant.now());
        customer.setUpdatedAt(customer.getCreatedAt());
        customerId = customerRepository.saveAndFlush(customer).getId();
        accountId = createAccount();
        mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"version\":0}"))
                .andExpect(status().isOk());
    }

    @AfterEach
    void removeTestRecords() {
        if (accountId != null) {
            ledgerAccountRepository.findByAccountId(accountId)
                    .ifPresent(mapping -> ledgerAccountRepository.deleteById(mapping.getId()));
            accountRepository.deleteById(accountId);
        }
        if (customerId != null) customerRepository.deleteById(customerId);
    }

    @Test
    void optimisticVersionRejectsUpdateThatCommitsAfterAnotherUpdate() throws Exception {
        CountDownLatch losingUpdateReachedFlush = new CountDownLatch(1);
        CountDownLatch allowLosingUpdateToFlush = new CountDownLatch(1);
        AtomicBoolean blockOneUpdate = new AtomicBoolean(true);
        PreUpdateEventListener listener = new PreUpdateEventListener() {
            @Override
            public boolean onPreUpdate(PreUpdateEvent event) {
                if (event.getEntity() instanceof Account && blockOneUpdate.getAndSet(false)) {
                    losingUpdateReachedFlush.countDown();
                    await(allowLosingUpdateToFlush);
                }
                return false;
            }
        };
        EventListenerRegistry listenerRegistry = entityManagerFactory.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry().getService(EventListenerRegistry.class);
        listenerRegistry.getEventListenerGroup(EventType.PRE_UPDATE).appendListener(listener);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<MvcResult> losingUpdate = executor.submit(() -> mockMvc.perform(
                            put("/api/accounts/" + accountId + "/status")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"status\":\"ACTIVE\",\"version\":1}"))
                    .andReturn());
            assertTrue(losingUpdateReachedFlush.await(10, TimeUnit.SECONDS));

            mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"SUSPENDED\",\"version\":1}"))
                    .andExpect(status().isOk());

            allowLosingUpdateToFlush.countDown();
            assertEquals(409, losingUpdate.get(10, TimeUnit.SECONDS).getResponse().getStatus());
            mockMvc.perform(get("/api/accounts/" + accountId))
                    .andExpect(status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("SUSPENDED"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.version").value(2));
        } finally {
            allowLosingUpdateToFlush.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void activationWaitsForCustomerDeactivationAndThenReturnsConflict() throws Exception {
        CountDownLatch customerLockedForDeactivation = new CountDownLatch(1);
        CountDownLatch allowDeactivationToCommit = new CountDownLatch(1);
        CountDownLatch activationAttempted = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> deactivation = executor.submit(() -> inTransaction(() -> {
                Customer locked = customerRepository.findByIdForUpdate(customerId).orElseThrow();
                customerLockedForDeactivation.countDown();
                await(allowDeactivationToCommit);
                locked.setStatus(CustomerStatus.INACTIVE);
                customerRepository.saveAndFlush(locked);
                return null;
            }));
            assertTrue(customerLockedForDeactivation.await(5, TimeUnit.SECONDS));

            Future<MvcResult> activation = executor.submit(() -> {
                activationAttempted.countDown();
                return mockMvc.perform(put("/api/accounts/" + accountId + "/status")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"ACTIVE\",\"version\":1}"))
                        .andReturn();
            });
            assertTrue(activationAttempted.await(5, TimeUnit.SECONDS));
            Thread.sleep(150);
            assertFalse(activation.isDone(), "Activation should wait for the customer row lock");

            allowDeactivationToCommit.countDown();
            deactivation.get(5, TimeUnit.SECONDS);
            assertEquals(409, activation.get(5, TimeUnit.SECONDS).getResponse().getStatus());
            mockMvc.perform(get("/api/accounts/" + accountId))
                    .andExpect(status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("SUSPENDED"));
        } finally {
            allowDeactivationToCommit.countDown();
            executor.shutdownNow();
        }
    }

    private Long createAccount() throws Exception {
        var result = mockMvc.perform(post("/api/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + customerId + ",\"type\":\"SAVINGS\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.get("id").asLong();
    }

    private <T> T inTransaction(java.util.concurrent.Callable<T> action) {
        return new TransactionTemplate(transactionManager).execute(transactionStatus -> {
            try {
                return action.call();
            } catch (RuntimeException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    private void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while coordinating account concurrency test", exception);
        }
    }
}
