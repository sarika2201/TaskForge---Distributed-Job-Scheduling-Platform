package com.taskforge.controlplane.repository;

import com.taskforge.controlplane.entity.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Repository for AuditLog entity.
 *
 * AuditLogs are immutable. We only write them — never update or delete.
 * The two query methods cover the two main audit use-cases:
 * 1. "Show me everything actor X did" (compliance, security review)
 * 2. "Show me the history of entity Y" (debugging, change tracking)
 */
@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    Page<AuditLog> findByActorUserId(UUID userId, Pageable pageable);

    Page<AuditLog> findByEntityTypeAndEntityId(String entityType, String entityId, Pageable pageable);
}
