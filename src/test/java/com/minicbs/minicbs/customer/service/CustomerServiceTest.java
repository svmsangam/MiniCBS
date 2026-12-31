package com.minicbs.minicbs.customer.service;

import com.minicbs.minicbs.customer.dto.CreateCustomerRequest;
import com.minicbs.minicbs.customer.dto.CustomerResponse;
import com.minicbs.minicbs.customer.dto.UpdateCustomerRequest;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import com.minicbs.minicbs.operations.audit.entity.AuditEntityType;
import com.minicbs.minicbs.operations.audit.entity.AuditEventType;
import com.minicbs.minicbs.operations.audit.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:15:30Z");
    private static final Instant CREATED = Instant.parse("2026-02-01T09:00:00Z");

    @Mock
    private CustomerRepository customerRepository;
    @Mock
    private AuditService auditService;

    private CustomerService customerService;

    @BeforeEach
    void setUp() {
        customerService = new CustomerService(customerRepository, Clock.fixed(NOW, ZoneOffset.UTC), auditService);
    }

    @Test
    void registrationAssignsActiveAndServerManagedTimestamps() {
        CreateCustomerRequest request = new CreateCustomerRequest();
        request.setFirstName("Alex");
        request.setMiddleName("Taylor");
        request.setLastName("Morgan");
        request.setAddress("42 Example Street");
        request.setEmail("alex@example.test");
        request.setPhoneNumber("+1-555-0100");
        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(invocation -> {
            Customer saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 41L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        CustomerResponse response = customerService.register(request);

        assertEquals(41L, response.getId());
        assertEquals(CustomerStatus.ACTIVE, response.getStatus());
        assertEquals(NOW, response.getCreatedAt());
        assertEquals(NOW, response.getUpdatedAt());
        assertEquals(0L, response.getVersion());
        verify(customerRepository).saveAndFlush(any(Customer.class));
        verify(auditService).record(AuditEventType.CUSTOMER_REGISTERED, AuditEntityType.CUSTOMER, 41L);
    }

    @Test
    void updateRetainsIdentifierAndCreatedAtWhileUpdatingFieldsStatusAndTimestamp() {
        Customer existing = new Customer();
        ReflectionTestUtils.setField(existing, "id", 42L);
        ReflectionTestUtils.setField(existing, "version", 3L);
        existing.setFirstName("Alex");
        existing.setLastName("Morgan");
        existing.setStatus(CustomerStatus.ACTIVE);
        existing.setCreatedAt(CREATED);
        existing.setUpdatedAt(CREATED);
        when(customerRepository.findById(42L)).thenReturn(Optional.of(existing));
        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(invocation -> {
            Customer saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "version", 4L);
            return saved;
        });

        UpdateCustomerRequest request = new UpdateCustomerRequest();
        request.setFirstName("Alexandra");
        request.setLastName("Morgan");
        request.setStatus(CustomerStatus.INACTIVE);
        request.setVersion(3L);

        CustomerResponse response = customerService.update(42L, request);

        assertEquals(42L, response.getId());
        assertEquals(CREATED, response.getCreatedAt());
        assertEquals(NOW, response.getUpdatedAt());
        assertEquals(CustomerStatus.INACTIVE, response.getStatus());
        assertEquals(4L, response.getVersion());
        assertTrue(response.getUpdatedAt().isAfter(response.getCreatedAt()));
        verify(customerRepository).saveAndFlush(existing);
        verify(auditService).record(AuditEventType.CUSTOMER_UPDATED, AuditEntityType.CUSTOMER, 42L);
    }
}
