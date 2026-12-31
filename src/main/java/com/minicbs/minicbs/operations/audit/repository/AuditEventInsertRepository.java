package com.minicbs.minicbs.operations.audit.repository;

import com.minicbs.minicbs.operations.audit.entity.AuditEvent;

public interface AuditEventInsertRepository {
    AuditEvent insert(AuditEvent auditEvent);
}
