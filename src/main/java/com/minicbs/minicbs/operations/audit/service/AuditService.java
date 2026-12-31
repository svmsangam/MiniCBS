package com.minicbs.minicbs.operations.audit.service;

import com.minicbs.minicbs.operations.CorrelationIdFilter;
import com.minicbs.minicbs.operations.audit.entity.AuditEntityType;
import com.minicbs.minicbs.operations.audit.entity.AuditEvent;
import com.minicbs.minicbs.operations.audit.entity.AuditEventType;
import com.minicbs.minicbs.operations.audit.repository.AuditEventRepository;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

@Service
public class AuditService {

    private final AuditEventRepository auditEventRepository;
    private final Clock clock;

    public AuditService(AuditEventRepository auditEventRepository, Clock clock) {
        this.auditEventRepository = auditEventRepository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEvent record(AuditEventType eventType, AuditEntityType entityType, Long entityReference) {
        return record(eventType, entityType, entityReference, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEvent record(AuditEventType eventType, AuditEntityType entityType,
                             Long entityReference, String actorReference) {
        AuditEvent event = new AuditEvent();
        event.setEventType(eventType);
        event.setEntityType(entityType);
        event.setEntityReference(entityReference);
        event.setOccurredAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        event.setActorReference(actorReference);
        event.setCorrelationId(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY));
        return auditEventRepository.insert(event);
    }
}
