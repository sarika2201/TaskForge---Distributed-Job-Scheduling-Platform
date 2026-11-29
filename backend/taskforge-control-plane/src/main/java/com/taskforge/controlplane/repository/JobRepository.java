package com.taskforge.controlplane.repository;

import com.taskforge.common.model.JobStatus;
import com.taskforge.controlplane.entity.Job;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository for Job entity operations.
 *
 * findDueJobs is the critical scheduler query: it fetches SCHEDULED jobs whose nextRunAt
 * is in the past, ordered so the most overdue jobs are dispatched first.
 * We use JPQL here (not native SQL) so Hibernate handles mapping, but the underlying
 * SQL hits the partial index defined in V3__create_jobs.sql for performance.
 *
 * findByCreatedByIdAndIdempotencyKey supports client-side idempotency: a client that
 * resubmits the same job twice gets the same job back rather than creating a duplicate.
 */
@Repository
public interface JobRepository extends JpaRepository<Job, UUID>, JpaSpecificationExecutor<Job> {

    @Override
    @EntityGraph(attributePaths = "createdBy")
    Page<Job> findAll(Specification<Job> spec, Pageable pageable);

    @EntityGraph(attributePaths = "createdBy")
    Optional<Job> findWithCreatorById(UUID id);

    Page<Job> findByStatus(JobStatus status, Pageable pageable);

    Page<Job> findByCreatedById(UUID userId, Pageable pageable);

    @EntityGraph(attributePaths = "createdBy")
    Optional<Job> findByCreatedByIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    /**
     * Finds jobs that are due for execution: status = SCHEDULED and nextRunAt <= now.
     * Results are ordered oldest-due-first to prevent starvation.
     * The Pageable limit controls how many jobs the scheduler claims per tick.
     */
    @Query("SELECT j FROM Job j WHERE j.status = :status AND j.schedule.nextRunAt <= :now " +
           "ORDER BY j.schedule.nextRunAt ASC")
    List<Job> findDueJobs(@Param("status") JobStatus status,
                          @Param("now") Instant now,
                          Pageable pageable);

    /**
     * Claims a bounded batch of due ACTIVE jobs using PostgreSQL row-level locking
     * ({@code FOR UPDATE SKIP LOCKED}) so concurrent scheduler replicas never claim the same job.
     */
    @Query(value = "SELECT * FROM jobs WHERE status = 'ACTIVE' AND next_run_at IS NOT NULL " +
                   "AND next_run_at <= :now ORDER BY next_run_at ASC LIMIT :limit " +
                   "FOR UPDATE SKIP LOCKED",
           nativeQuery = true)
    List<Job> claimDueJobs(@Param("now") Instant now, @Param("limit") int limit);
}
