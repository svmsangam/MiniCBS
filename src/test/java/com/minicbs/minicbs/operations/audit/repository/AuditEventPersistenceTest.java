package com.minicbs.minicbs.operations.audit.repository;

import com.minicbs.minicbs.operations.audit.entity.AuditEntityType;
import com.minicbs.minicbs.operations.audit.entity.AuditEvent;
import com.minicbs.minicbs.operations.audit.entity.AuditEventType;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.CrudRepository;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Method;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class AuditEventPersistenceTest {

    @Autowired private AuditEventRepository auditEventRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void migratesAuditEventsTableWithExpectedTypesAndBounds() {
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'audit_events'
                ORDER BY ordinal_position
                """, String.class);
        assertEquals(List.of("id", "event_type", "entity_type", "entity_reference",
                "occurred_at", "actor_reference", "correlation_id"), columns);

        assertEquals("bigint", columnValue("data_type", "id"));
        assertEquals("character varying", columnValue("data_type", "event_type"));
        assertEquals("character varying", columnValue("data_type", "entity_type"));
        assertEquals("bigint", columnValue("data_type", "entity_reference"));
        assertEquals("timestamp with time zone", columnValue("data_type", "occurred_at"));
        assertEquals("character varying", columnValue("data_type", "actor_reference"));
        assertEquals("character varying", columnValue("data_type", "correlation_id"));

        assertEquals(32L, longColumnValue("character_maximum_length", "event_type"));
        assertEquals(32L, longColumnValue("character_maximum_length", "entity_type"));
        assertEquals(128L, longColumnValue("character_maximum_length", "actor_reference"));
        assertEquals(128L, longColumnValue("character_maximum_length", "correlation_id"));
        assertEquals("NO", columnValue("is_nullable", "event_type"));
        assertEquals("NO", columnValue("is_nullable", "entity_type"));
        assertEquals("NO", columnValue("is_nullable", "entity_reference"));
        assertEquals("NO", columnValue("is_nullable", "occurred_at"));
        assertEquals("YES", columnValue("is_nullable", "actor_reference"));
        assertEquals("YES", columnValue("is_nullable", "correlation_id"));
    }

    @Test
    void persistsAndReadsMinimalIdentifyingContextWithoutPayloadColumns() {
        Instant occurredAt = Instant.parse("2026-01-02T03:04:05.123456Z");
        AuditEvent saved = insertAuditEvent(AuditEventType.DEPOSIT_COMPLETED,
                AuditEntityType.FINANCIAL_TRANSACTION, 42L, occurredAt, "operator-7", "corr-123");
        entityManager.clear();

        AuditEvent loaded = auditEventRepository.findById(saved.getId()).orElseThrow();
        assertEquals(saved.getId(), loaded.getId());
        assertEquals(AuditEventType.DEPOSIT_COMPLETED, loaded.getEventType());
        assertEquals(AuditEntityType.FINANCIAL_TRANSACTION, loaded.getEntityType());
        assertEquals(42L, loaded.getEntityReference());
        assertEquals(occurredAt, loaded.getOccurredAt());
        assertEquals("operator-7", loaded.getActorReference());
        assertEquals("corr-123", loaded.getCorrelationId());

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT * FROM audit_events WHERE id = ?", saved.getId());
        assertEquals(Set.of("id", "event_type", "entity_type", "entity_reference",
                "occurred_at", "actor_reference", "correlation_id"), stored.keySet());
        assertEquals("DEPOSIT_COMPLETED", stored.get("event_type"));
        assertEquals("FINANCIAL_TRANSACTION", stored.get("entity_type"));
        assertEquals(42L, ((Number) stored.get("entity_reference")).longValue());
        assertNotNull(stored.get("occurred_at"));
        assertEquals("operator-7", stored.get("actor_reference"));
        assertEquals("corr-123", stored.get("correlation_id"));

        assertTrue(auditEventRepository.findAllByOrderByIdAsc().stream()
                .anyMatch(event -> saved.getId().equals(event.getId())));
    }

    @Test
    void persistsAuditEventWithOptionalActorAndCorrelationAbsent() {
        AuditEvent saved = insertAuditEvent(AuditEventType.CUSTOMER_REGISTERED,
                AuditEntityType.CUSTOMER, 7L, Instant.parse("2026-02-03T04:05:06Z"), null, null);
        entityManager.clear();

        AuditEvent loaded = auditEventRepository.findById(saved.getId()).orElseThrow();
        assertNull(loaded.getActorReference());
        assertNull(loaded.getCorrelationId());
    }

    @Test
    void databaseRejectsUnsupportedEventType() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO audit_events (event_type, entity_type, entity_reference, occurred_at)
                VALUES ('INVALID_EVENT', 'CUSTOMER', 1, ?)
                """, Timestamp.from(Instant.parse("2026-01-02T03:04:05Z"))));
    }

    @Test
    void databaseRejectsUnsupportedEntityType() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO audit_events (event_type, entity_type, entity_reference, occurred_at)
                VALUES ('CUSTOMER_REGISTERED', 'INVALID_ENTITY', 1, ?)
                """, Timestamp.from(Instant.parse("2026-01-02T03:04:05Z"))));
    }

    @Test
    void databaseRejectsNonPositiveEntityReference() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO audit_events (event_type, entity_type, entity_reference, occurred_at)
                VALUES ('CUSTOMER_REGISTERED', 'CUSTOMER', 0, ?)
                """, Timestamp.from(Instant.parse("2026-01-02T03:04:05Z"))));
    }

    @Test
    void repositoryExposesNoUpdateOrDeleteOperations() {
        assertFalse(CrudRepository.class.isAssignableFrom(AuditEventRepository.class));
        assertFalse(JpaRepository.class.isAssignableFrom(AuditEventRepository.class));

        Set<String> methodNames = Arrays.stream(AuditEventRepository.class.getMethods())
                .map(Method::getName)
                .collect(Collectors.toSet());
        assertEquals(Set.of("insert", "findById", "findAllByOrderByIdAsc"), methodNames);
    }

    @Test
    void hibernateIgnoresAttemptsToModifyPersistedAuditEvent() {
        AuditEvent saved = insertAuditEvent(AuditEventType.ACCOUNT_CREATED,
                AuditEntityType.ACCOUNT, 11L, Instant.parse("2026-01-02T03:04:05Z"),
                "operator-7", "corr-123");
        entityManager.clear();

        AuditEvent loaded = auditEventRepository.findById(saved.getId()).orElseThrow();
        loaded.setEventType(AuditEventType.CUSTOMER_UPDATED);
        loaded.setActorReference("changed-actor");
        entityManager.flush();
        entityManager.clear();

        AuditEvent reloaded = auditEventRepository.findById(saved.getId()).orElseThrow();
        assertEquals(AuditEventType.ACCOUNT_CREATED, reloaded.getEventType());
        assertEquals(AuditEntityType.ACCOUNT, reloaded.getEntityType());
        assertEquals(11L, reloaded.getEntityReference());
        assertEquals("operator-7", reloaded.getActorReference());
    }

    private AuditEvent insertAuditEvent(AuditEventType eventType, AuditEntityType entityType,
                                        Long entityReference, Instant occurredAt,
                                        String actorReference, String correlationId) {
        AuditEvent event = new AuditEvent();
        event.setEventType(eventType);
        event.setEntityType(entityType);
        event.setEntityReference(entityReference);
        event.setOccurredAt(occurredAt);
        event.setActorReference(actorReference);
        event.setCorrelationId(correlationId);
        AuditEvent saved = auditEventRepository.insert(event);
        assertNotNull(saved.getId());
        return saved;
    }

    private String columnValue(String property, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT " + property + " FROM information_schema.columns "
                        + "WHERE table_schema = current_schema() AND table_name = 'audit_events' "
                        + "AND column_name = ?",
                String.class, column);
    }

    private Long longColumnValue(String property, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT " + property + " FROM information_schema.columns "
                        + "WHERE table_schema = current_schema() AND table_name = 'audit_events' "
                        + "AND column_name = ?",
                Long.class, column);
    }
}
