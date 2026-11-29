package com.taskforge.controlplane.repository;

import com.taskforge.controlplane.entity.ExecutionLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Repository for ExecutionLog entity.
 *
 * ExecutionLogs are append-only records. We never update or delete them —
 * they form an immutable audit trail of what happened during a job execution.
 *
 * findByExecutionIdOrderByLoggedAtAsc returns logs in chronological order,
 * which is the natural viewing order (earliest log first).
 */
@Repository
public interface ExecutionLogRepository extends JpaRepository<ExecutionLog, Long> {

    List<ExecutionLog> findByExecutionIdOrderByLoggedAtAsc(UUID executionId);

    Page<ExecutionLog> findByExecutionId(UUID executionId, Pageable pageable);
}
