package com.minicbs.minicbs.operations.audit.service;

import com.minicbs.minicbs.operations.CorrelationIdFilter;
import com.minicbs.minicbs.operations.audit.entity.AuditEntityType;
import com.minicbs.minicbs.operations.audit.entity.AuditEvent;
import com.minicbs.minicbs.operations.audit.entity.AuditEventType;
import com.minicbs.minicbs.operations.audit.repository.AuditEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
class AuditServiceIntegrationTest {

    private static final String MDC_KEY = CorrelationIdFilter.CORRELATION_ID_MDC_KEY;
    private static final String FAILURE_CORRELATION_ID = "audit-insert-failure-correlation";

    @Autowired private AuditService auditService;
    @Autowired private AuditEventRepository auditEventRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;
    private List<Long> createdAuditEventIds;
    private String customerFirstName;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        createdAuditEventIds = new ArrayList<>();
        customerFirstName = "AuditRollback" + UUID.randomUUID();
        MDC.clear();
        removeAuditInsertFailureTrigger();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        removeAuditInsertFailureTrigger();
        for (Long id : createdAuditEventIds) {
            jdbcTemplate.update("DELETE FROM audit_events WHERE id = ?", id);
        }
        jdbcTemplate.update("DELETE FROM customers WHERE first_name = ?", customerFirstName);
    }

    @Test
    void requiresAnExistingTransactionAndPersistsNothingOutsideOne() {
        long entityReference = uniqueEntityReference();

        assertThrows(IllegalTransactionStateException.class, () -> auditService.record(
                AuditEventType.CUSTOMER_REGISTERED, AuditEntityType.CUSTOMER, entityReference));

        assertEquals(0L, countAuditEvents(entityReference));
    }

    @Test
    void recordsWithinCallerTransactionAndCapturesCorrelationContext() {
        MDC.put(MDC_KEY, "audit-correlation-42");
        long entityReference = uniqueEntityReference();
        Instant before = Instant.now().minusSeconds(1);

        AuditEvent saved = transactionTemplate.execute(status -> auditService.record(
                AuditEventType.ACCOUNT_CREATED, AuditEntityType.ACCOUNT, entityReference));
        assertNotNull(saved);
        createdAuditEventIds.add(saved.getId());

        AuditEvent loaded = read(saved.getId());
        assertEquals(AuditEventType.ACCOUNT_CREATED, loaded.getEventType());
        assertEquals(AuditEntityType.ACCOUNT, loaded.getEntityType());
        assertEquals(entityReference, loaded.getEntityReference());
        assertEquals("audit-correlation-42", loaded.getCorrelationId());
        assertNull(loaded.getActorReference());
        assertNotNull(loaded.getOccurredAt());
        assertFalse(loaded.getOccurredAt().isBefore(before));
        assertFalse(loaded.getOccurredAt().isAfter(Instant.now().plusSeconds(1)));
    }

    @Test
    void storesNullCorrelationWhenMdcContextIsUnavailable() {
        long entityReference = uniqueEntityReference();

        AuditEvent saved = transactionTemplate.execute(status -> auditService.record(
                AuditEventType.WITHDRAWAL_COMPLETED, AuditEntityType.FINANCIAL_TRANSACTION,
                entityReference));
        assertNotNull(saved);
        createdAuditEventIds.add(saved.getId());

        AuditEvent loaded = read(saved.getId());
        assertNull(loaded.getCorrelationId());
        assertNull(loaded.getActorReference());
    }

    @Test
    void keepsExplicitActorSeparateFromCorrelationId() {
        MDC.put(MDC_KEY, "audit-correlation-99");
        long entityReference = uniqueEntityReference();

        AuditEvent saved = transactionTemplate.execute(status -> auditService.record(
                AuditEventType.CUSTOMER_UPDATED, AuditEntityType.CUSTOMER, entityReference,
                "operator-17"));
        assertNotNull(saved);
        createdAuditEventIds.add(saved.getId());

        AuditEvent loaded = read(saved.getId());
        assertEquals("operator-17", loaded.getActorReference());
        assertEquals("audit-correlation-99", loaded.getCorrelationId());
        assertFalse(loaded.getActorReference().equals(loaded.getCorrelationId()));
    }

    @Test
    void rollsBackAuditEventWithCallerTransaction() {
        long entityReference = uniqueEntityReference();

        transactionTemplate.executeWithoutResult(status -> {
            auditService.record(AuditEventType.TRANSFER_COMPLETED,
                    AuditEntityType.FINANCIAL_TRANSACTION, entityReference);
            status.setRollbackOnly();
        });

        assertEquals(0L, countAuditEvents(entityReference));
    }

    @Test
    void propagatesPersistenceFailureAndRollsBackCallerTransaction() {
        installAuditInsertFailureTrigger();
        MDC.put(MDC_KEY, FAILURE_CORRELATION_ID);
        long entityReference = uniqueEntityReference();

        assertThrows(DataIntegrityViolationException.class,
                () -> transactionTemplate.executeWithoutResult(status -> {
                    insertCustomerMarker();
                    auditService.record(AuditEventType.CUSTOMER_REGISTERED,
                            AuditEntityType.CUSTOMER, entityReference);
                }));

        assertEquals(0L, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM customers WHERE first_name = ?",
                Long.class, customerFirstName));
        assertEquals(0L, countAuditEvents(entityReference));
    }

    private AuditEvent read(Long auditEventId) {
        AuditEvent loaded = transactionTemplate.execute(
                status -> auditEventRepository.findById(auditEventId).orElseThrow());
        assertNotNull(loaded);
        return loaded;
    }

    private long countAuditEvents(long entityReference) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_events WHERE entity_reference = ?",
                Long.class, entityReference);
        return count == null ? 0L : count;
    }

    private long uniqueEntityReference() {
        long value = System.nanoTime();
        return value > 0 ? value : -value;
    }

    private void insertCustomerMarker() {
        Instant now = Instant.now();
        jdbcTemplate.update("""
                INSERT INTO customers
                    (first_name, last_name, status, created_at, updated_at, version)
                VALUES (?, 'Rollback', 'ACTIVE', ?, ?, 0)
                """, customerFirstName, Timestamp.from(now), Timestamp.from(now));
    }

    private void installAuditInsertFailureTrigger() {
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION minicbs_fail_audit_event_insert()
                RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.correlation_id = 'audit-insert-failure-correlation' THEN
                        RAISE EXCEPTION 'forced audit event insert failure' USING ERRCODE='23514';
                    END IF;
                    RETURN NEW;
                END $$
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER tr_fail_audit_event_insert
                BEFORE INSERT ON audit_events
                FOR EACH ROW EXECUTE FUNCTION minicbs_fail_audit_event_insert()
                """);
    }

    private void removeAuditInsertFailureTrigger() {
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS tr_fail_audit_event_insert ON audit_events");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS minicbs_fail_audit_event_insert()");
    }
}
