package com.minicbs.minicbs.customer.concurrency;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PreUpdateEvent;
import org.hibernate.event.spi.PreUpdateEventListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CustomerConcurrentUpdateTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private CustomerRepository customerRepository;

    @BeforeEach
    void clearCustomers() { customerRepository.deleteAll(); }

    @AfterEach
    void removeTestCustomers() { customerRepository.deleteAll(); }

    @Test
    void jpaVersionRejectsLoserWhenAnotherTransactionCommitsAfterLoad() throws Exception {
        MvcResult createdResult = mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Alex\",\"lastName\":\"Morgan\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode created = objectMapper.readTree(createdResult.getResponse().getContentAsString());
        long id = created.get("id").asLong();

        CountDownLatch loserReachedFlush = new CountDownLatch(1);
        CountDownLatch allowLoserToFlush = new CountDownLatch(1);
        AtomicBoolean blockOneRequest = new AtomicBoolean(true);
        PreUpdateEventListener listener = new PreUpdateEventListener() {
            @Override
            public boolean onPreUpdate(PreUpdateEvent event) {
                if (event.getEntity() instanceof Customer && blockOneRequest.getAndSet(false)) {
                    loserReachedFlush.countDown();
                    try {
                        if (!allowLoserToFlush.await(15, TimeUnit.SECONDS)) {
                            throw new AssertionError("Timed out waiting to release the losing update");
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError("Interrupted while coordinating concurrent updates", exception);
                    }
                }
                return false;
            }
        };
        EventListenerRegistry listenerRegistry = entityManagerFactory.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry().getService(EventListenerRegistry.class);
        listenerRegistry.getEventListenerGroup(EventType.PRE_UPDATE).appendListener(listener);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<MvcResult> losingRequest = executor.submit(() -> mockMvc.perform(
                            put("/api/customers/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                                    {"firstName":"Losing update","lastName":"Morgan","address":"loser","status":"ACTIVE","version":0}
                                    """))
                    .andReturn());
            assertTrue(loserReachedFlush.await(10, TimeUnit.SECONDS), "Losing request should load the row before blocking");

            mockMvc.perform(put("/api/customers/" + id).contentType(MediaType.APPLICATION_JSON).content("""
                            {"firstName":"Winning update","lastName":"Morgan","address":"winner","status":"INACTIVE","version":0}
                            """))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));

            allowLoserToFlush.countDown();
            assertEquals(409, losingRequest.get(10, TimeUnit.SECONDS).getResponse().getStatus());
            mockMvc.perform(get("/api/customers/" + id)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.firstName").value("Winning update"))
                    .andExpect(jsonPath("$.address").value("winner"))
                    .andExpect(jsonPath("$.status").value("INACTIVE"))
                    .andExpect(jsonPath("$.version").value(1));
        } finally {
            allowLoserToFlush.countDown();
            executor.shutdownNow();
        }
    }
}
