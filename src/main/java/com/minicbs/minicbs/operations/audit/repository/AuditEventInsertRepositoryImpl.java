package com.minicbs.minicbs.operations.audit.repository;

import com.minicbs.minicbs.operations.audit.entity.AuditEvent;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

public class AuditEventInsertRepositoryImpl implements AuditEventInsertRepository {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public AuditEvent insert(AuditEvent auditEvent) {
        entityManager.persist(auditEvent);
        entityManager.flush();
        return auditEvent;
    }
}
