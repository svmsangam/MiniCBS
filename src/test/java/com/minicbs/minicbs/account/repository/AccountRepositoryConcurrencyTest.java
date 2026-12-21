package com.minicbs.minicbs.account.repository;

import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class AccountRepositoryConcurrencyTest {

    @Autowired private AccountRepository accountRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    private Long testCustomerId;

    @AfterEach
    void removeTestCustomer() {
        if (testCustomerId != null) {
            customerRepository.deleteById(testCustomerId);
        }
    }

    @Test
    void postgresSequenceReturnsDistinctValuesAcrossConcurrentTransactions() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(8);
        Set<Long> values = ConcurrentHashMap.newKeySet();
        try {
            var futures = IntStream.range(0, 32)
                    .mapToObj(ignored -> executor.submit(() -> values.add(nextValueInNewTransaction())))
                    .toList();
            for (Future<Boolean> future : futures) {
                assertTrue(future.get(10, TimeUnit.SECONDS));
            }
            assertEquals(32, values.size());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void accountBalanceColumnUsesNineteenDigitsAndTwoDecimalPlaces() {
        Integer precision = jdbcTemplate.queryForObject("""
                SELECT numeric_precision FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'accounts' AND column_name = 'balance'
                """, Integer.class);
        Integer scale = jdbcTemplate.queryForObject("""
                SELECT numeric_scale FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'accounts' AND column_name = 'balance'
                """, Integer.class);

        assertEquals(19, precision);
        assertEquals(2, scale);
    }

    @Test
    void customerStatusChangeWaitsForAccountEligibilityLock() throws Exception {
        Customer customer = new Customer();
        customer.setFirstName("Lock");
        customer.setLastName("Test");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(Instant.now());
        customer.setUpdatedAt(customer.getCreatedAt());
        testCustomerId = customerRepository.saveAndFlush(customer).getId();

        CountDownLatch eligibilityLockHeld = new CountDownLatch(1);
        CountDownLatch allowEligibilityCheckToFinish = new CountDownLatch(1);
        CountDownLatch statusUpdateAttempted = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> accountCreationCheck = executor.submit(() -> inTransaction(() -> {
                customerRepository.findByIdForUpdate(testCustomerId).orElseThrow();
                eligibilityLockHeld.countDown();
                await(allowEligibilityCheckToFinish);
                return null;
            }));
            assertTrue(eligibilityLockHeld.await(5, TimeUnit.SECONDS));

            Future<?> customerDeactivation = executor.submit(() -> {
                statusUpdateAttempted.countDown();
                return inTransaction(() -> {
                    Customer locked = customerRepository.findByIdForUpdate(testCustomerId).orElseThrow();
                    locked.setStatus(CustomerStatus.INACTIVE);
                    customerRepository.saveAndFlush(locked);
                    return null;
                });
            });
            assertTrue(statusUpdateAttempted.await(5, TimeUnit.SECONDS));
            Thread.sleep(150);
            assertFalse(customerDeactivation.isDone(), "Status update should wait for the customer row lock");

            allowEligibilityCheckToFinish.countDown();
            accountCreationCheck.get(5, TimeUnit.SECONDS);
            customerDeactivation.get(5, TimeUnit.SECONDS);
            assertEquals(CustomerStatus.INACTIVE,
                    customerRepository.findById(testCustomerId).orElseThrow().getStatus());
        } finally {
            allowEligibilityCheckToFinish.countDown();
            executor.shutdownNow();
        }
    }

    private Long nextValueInNewTransaction() {
        return inTransaction(() -> accountRepository.nextAccountNumberValue());
    }

    private <T> T inTransaction(java.util.concurrent.Callable<T> action) {
        return new TransactionTemplate(transactionManager).execute(status -> {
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
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while coordinating account concurrency test", exception);
        }
    }
}
