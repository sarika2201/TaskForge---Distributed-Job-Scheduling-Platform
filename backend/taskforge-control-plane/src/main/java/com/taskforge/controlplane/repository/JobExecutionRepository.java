package com.taskforge.controlplane.repository;

import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.controlplane.entity.JobExecution;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository for JobExecution entity operations.
 *
 * findExpiredLeases is used by the lease-reclaimer: it finds RUNNING executions where the
 * worker's lease timestamp has passed. This catches crashed workers that never sent a final
 * status update.
 *
 * findByStatusAndNextRetryAtBefore is used by the retry-promoter: it moves RETRY_WAITING
 * executions back to QUEUED once their back-off delay has elapsed.
 */
@Repository
public interface JobExecutionRepository extends JpaRepository<JobExecution, UUID> {

    Page<JobExecution> findByJobId(UUID jobId, Pageable pageable);

    Page<JobExecution> findByStatus(ExecutionStatus status, Pageable pageable);

    Optional<JobExecution> findByIdempotencyKey(String idempotencyKey);

    boolean existsByIdempotencyKey(String idempotencyKey);

    List<JobExecution> findByStatusAndLeaseExpiresAtBefore(ExecutionStatus status, Instant now);

    List<JobExecution> findByStatusAndNextRetryAtBefore(ExecutionStatus status, Instant now);

    Page<JobExecution> findByJobIdAndStatus(UUID jobId, ExecutionStatus status, Pageable pageable);

    boolean existsByJobId(UUID jobId);

    boolean existsByJobIdAndStatusIn(UUID jobId, Collection<ExecutionStatus> statuses);

    /**
     * Finds RUNNING executions whose lease has expired.
     * These represent crashed or stalled workers that must be reclaimed so the job can be retried.
     * Uses JPQL — the idx_executions_running_leases index in V4 makes this efficient.
     */
    @Query("SELECT e FROM JobExecution e WHERE e.status = 'RUNNING' AND e.leaseExpiresAt < :now")
    List<JobExecution> findExpiredLeases(@Param("now") Instant now);

    @Query(value = "SELECT * FROM job_executions WHERE status = 'RUNNING' AND lease_expires_at < :now " +
                   "ORDER BY lease_expires_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED",
           nativeQuery = true)
    List<JobExecution> claimExpiredLeases(@Param("now") Instant now, @Param("limit") int limit);

    /**
     * Claims a bounded batch of due RETRY_WAITING executions using {@code FOR UPDATE SKIP LOCKED}
     * so concurrent scheduler replicas never promote the same retry execution.
     */
    @Query(value = "SELECT * FROM job_executions WHERE status = 'RETRY_WAITING' " +
                   "AND next_retry_at IS NOT NULL AND next_retry_at <= :now " +
                   "ORDER BY next_retry_at ASC LIMIT :limit FOR UPDATE SKIP LOCKED",
           nativeQuery = true)
    List<JobExecution> claimDueRetries(@Param("now") Instant now, @Param("limit") int limit);
}
