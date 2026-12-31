package com.minicbs.minicbs.customer.service;

import com.minicbs.minicbs.customer.dto.CreateCustomerRequest;
import com.minicbs.minicbs.customer.dto.CustomerResponse;
import com.minicbs.minicbs.customer.dto.UpdateCustomerRequest;
import com.minicbs.minicbs.customer.entity.Customer;
import com.minicbs.minicbs.customer.entity.CustomerStatus;
import com.minicbs.minicbs.customer.exception.CustomerNotFoundException;
import com.minicbs.minicbs.customer.exception.CustomerVersionConflictException;
import com.minicbs.minicbs.customer.repository.CustomerRepository;
import com.minicbs.minicbs.operations.audit.entity.AuditEntityType;
import com.minicbs.minicbs.operations.audit.entity.AuditEventType;
import com.minicbs.minicbs.operations.audit.service.AuditService;
import com.minicbs.minicbs.operations.logging.OperationLog;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Slf4j
@Service
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final Clock clock;
    private final AuditService auditService;

    public CustomerService(CustomerRepository customerRepository, Clock customerClock,
                           AuditService auditService) {
        this.customerRepository = customerRepository;
        this.clock = customerClock;
        this.auditService = auditService;
    }

    @Transactional
    public CustomerResponse register(CreateCustomerRequest request) {
        OperationLog.debug(log, "customer.register", "started", "status=ACTIVE");
        Instant now = currentTimestamp();
        Customer customer = new Customer();
        customer.setFirstName(request.getFirstName());
        customer.setMiddleName(request.getMiddleName());
        customer.setLastName(request.getLastName());
        customer.setAddress(request.getAddress());
        customer.setEmail(request.getEmail());
        customer.setPhoneNumber(request.getPhoneNumber());
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(now);
        customer.setUpdatedAt(now);
        Customer saved = customerRepository.saveAndFlush(customer);
        auditService.record(AuditEventType.CUSTOMER_REGISTERED, AuditEntityType.CUSTOMER, saved.getId());
        OperationLog.infoAfterCommit(log, "customer.register", "committed",
                "customerId=" + saved.getId());
        return new CustomerResponse(saved);
    }

    @Transactional(readOnly = true)
    public CustomerResponse findById(Long customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseGet(() -> {
                    OperationLog.warn(log, "customer.findById", "rejected",
                            "reason=not_found customerId=" + customerId);
                    throw new CustomerNotFoundException(customerId);
                });
        OperationLog.debug(log, "customer.findById", "found", "customerId=" + customerId);
        return new CustomerResponse(customer);
    }

    @Transactional
    public CustomerResponse update(Long customerId, UpdateCustomerRequest request) {
        OperationLog.debug(log, "customer.update", "started",
                "customerId=" + customerId + " version=" + request.getVersion());
        Customer customer = customerRepository.findById(customerId)
                .orElseGet(() -> {
                    OperationLog.warn(log, "customer.update", "rejected",
                            "reason=not_found customerId=" + customerId);
                    throw new CustomerNotFoundException(customerId);
                });
        if (!Objects.equals(customer.getVersion(), request.getVersion())) {
            OperationLog.warn(log, "customer.update", "rejected",
                    "reason=version_conflict customerId=" + customerId);
            throw new CustomerVersionConflictException();
        }

        customer.setFirstName(request.getFirstName());
        customer.setMiddleName(request.getMiddleName());
        customer.setLastName(request.getLastName());
        customer.setAddress(request.getAddress());
        customer.setEmail(request.getEmail());
        customer.setPhoneNumber(request.getPhoneNumber());
        customer.setStatus(request.getStatus());
        customer.setUpdatedAt(currentTimestamp());

        Customer updated = customerRepository.saveAndFlush(customer);
        auditService.record(AuditEventType.CUSTOMER_UPDATED, AuditEntityType.CUSTOMER, updated.getId());
        OperationLog.infoAfterCommit(log, "customer.update", "committed",
                "customerId=" + updated.getId() + " status=" + updated.getStatus());
        return new CustomerResponse(updated);
    }

    private Instant currentTimestamp() {
        // PostgreSQL TIMESTAMP WITH TIME ZONE stores microsecond precision.
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
