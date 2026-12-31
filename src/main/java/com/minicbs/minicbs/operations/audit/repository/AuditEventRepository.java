package com.minicbs.minicbs.operations.audit.repository;

import com.minicbs.minicbs.operations.audit.entity.AuditEvent;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

public interface AuditEventRepository extends Repository<AuditEvent, Long>, AuditEventInsertRepository {
    Optional<AuditEvent> findById(Long id);

    List<AuditEvent> findAllByOrderByIdAsc();
}
