package com.minicbs.minicbs.customer.repository;

import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CustomerRepositoryTest {

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void persistsCustomerProfileWithGeneratedIdTimestampsAndVersion() {
        Instant timestamp = Instant.parse("2026-01-02T03:04:05.123456Z");
        Customer customer = customer("Alex", "Morgan");
        customer.setMiddleName("Taylor");
        customer.setAddress("42 Example Street");
        customer.setEmail("alex@example.test");
        customer.setPhoneNumber("+1-555-0100");
        customer.setCreatedAt(timestamp);
        customer.setUpdatedAt(timestamp);

        Customer saved = customerRepository.saveAndFlush(customer);
        Long generatedId = saved.getId();
        entityManager.clear();

        Customer loaded = customerRepository.findById(generatedId).orElseThrow();
        assertEquals("Alex", loaded.getFirstName());
        assertEquals("Taylor", loaded.getMiddleName());
        assertEquals("Morgan", loaded.getLastName());
        assertEquals("42 Example Street", loaded.getAddress());
        assertEquals("alex@example.test", loaded.getEmail());
        assertEquals("+1-555-0100", loaded.getPhoneNumber());
        assertEquals(CustomerStatus.ACTIVE, loaded.getStatus());
        assertEquals(timestamp, loaded.getCreatedAt());
        assertEquals(timestamp, loaded.getUpdatedAt());
        assertEquals(0L, loaded.getVersion());
    }

    @Test
    void acceptsNullOptionalFieldsAndSharedContactDetails() {
        Customer first = customer("Jamie", "Lee");
        first.setEmail("shared@example.test");
        first.setPhoneNumber("+1-555-0199");
        first.setCreatedAt(Instant.now());
        first.setUpdatedAt(first.getCreatedAt());

        Customer second = customer("Jordan", "Lee");
        second.setEmail("shared@example.test");
        second.setPhoneNumber("+1-555-0199");
        second.setCreatedAt(Instant.now());
        second.setUpdatedAt(second.getCreatedAt());

        customerRepository.saveAllAndFlush(List.of(first, second));
        Customer withoutOptionalFields = customer("Riley", "Park");
        withoutOptionalFields.setCreatedAt(Instant.now());
        withoutOptionalFields.setUpdatedAt(withoutOptionalFields.getCreatedAt());
        customerRepository.saveAndFlush(withoutOptionalFields);

        assertEquals(2, customerRepository.findAllByEmail("shared@example.test").size());
        Customer loaded = customerRepository.findById(withoutOptionalFields.getId()).orElseThrow();
        assertNull(loaded.getMiddleName());
        assertNull(loaded.getAddress());
        assertNull(loaded.getEmail());
        assertNull(loaded.getPhoneNumber());
    }

    @Test
    void acceptsMaximumProfileColumnLengths() {
        Customer customer = customer("F".repeat(100), "L".repeat(100));
        customer.setMiddleName("M".repeat(100));
        customer.setAddress("A".repeat(500));
        customer.setEmail("e".repeat(64) + "@" + "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(61));
        customer.setPhoneNumber("1".repeat(32));
        customer.setCreatedAt(Instant.now());
        customer.setUpdatedAt(customer.getCreatedAt());

        Customer saved = customerRepository.saveAndFlush(customer);
        entityManager.clear();

        Customer loaded = customerRepository.findById(saved.getId()).orElseThrow();
        assertEquals(100, loaded.getFirstName().length());
        assertEquals(100, loaded.getMiddleName().length());
        assertEquals(100, loaded.getLastName().length());
        assertEquals(500, loaded.getAddress().length());
        assertEquals(254, loaded.getEmail().length());
        assertEquals(32, loaded.getPhoneNumber().length());
    }

    @Test
    void databaseDefaultsStatusToActiveAndRejectsUnsupportedStatus() {
        Instant timestamp = Instant.parse("2026-01-02T03:04:05Z");
        jdbcTemplate.update("""
                INSERT INTO customers (first_name, last_name, created_at, updated_at, version)
                VALUES (?, ?, ?, ?, 0)
                """, "Default", "Status", Timestamp.from(timestamp), Timestamp.from(timestamp));

        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM customers WHERE first_name = ?", String.class, "Default");
        assertEquals("ACTIVE", status);

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO customers (first_name, last_name, status, created_at, updated_at, version)
                VALUES (?, ?, ?, ?, ?, 0)
                """, "Invalid", "Status", "SUSPENDED", Timestamp.from(timestamp), Timestamp.from(timestamp)));
    }

    private Customer customer(String firstName, String lastName) {
        Customer customer = new Customer();
        customer.setFirstName(firstName);
        customer.setLastName(lastName);
        customer.setStatus(CustomerStatus.ACTIVE);
        return customer;
    }
}
