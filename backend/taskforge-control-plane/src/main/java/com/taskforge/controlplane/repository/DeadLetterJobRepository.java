package com.taskforge.controlplane.repository;

import com.taskforge.controlplane.entity.DeadLetterJob;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repository for DeadLetterJob entity.
 *
 * Dead-letter jobs are executions that exhausted all retry attempts without succeeding.
 * They are stored here for:
 * - Manual review and debugging
 * - Operator-triggered replay (DLQ replay)
 *
 * findByReplayed(false) lets operators find all unresolved dead-letter jobs still awaiting action.
 */
@Repository
public interface DeadLetterJobRepository extends JpaRepository<DeadLetterJob, UUID> {

    Page<DeadLetterJob> findByJobId(UUID jobId, Pageable pageable);

    Page<DeadLetterJob> findByReplayed(boolean replayed, Pageable pageable);

    Optional<DeadLetterJob> findByExecutionId(UUID executionId);
}
