package com.taskforge.controlplane.entity;

import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.TriggerType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * A concrete execution run of a {@link Job}, including all retry attempts within one logical run.
 *
 * <p>Key concurrency guarantees:
 * <ul>
 *   <li>{@code idempotencyKey} (UNIQUE) prevents the scheduler from creating two executions
 *       for the same scheduled slot.</li>
 *   <li>{@code fencingToken} is incremented on every lease acquisition and reclaim.
 *       Workers must pass the matching token when writing back state so zombie (slow/crashed)
 *       workers are safely rejected.</li>
 *   <li>{@code version} provides Hibernate-level optimistic locking for the Control Plane.</li>
 * </ul>
 */
@Entity
@Table(name = "job_executions")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false, updatable = false)
    private Job job;

    /** Deduplication key — prevents duplicate rows for the same scheduled slot. */
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 160)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    @Builder.Default
    private ExecutionStatus status = ExecutionStatus.SCHEDULED;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private JobPriority priority;

    @Column(name = "attempt_count", nullable = false)
    @Builder.Default
    private int attemptCount = 0;

    @Column(name = "max_retries", nullable = false)
    private int maxRetries;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 20)
    private TriggerType triggerType;

    // ---- Lifecycle timestamps -------------------------------------------------
    @Column(name = "scheduled_at", nullable = false)
    private Instant scheduledAt;

    @Column(name = "queued_at")
    private Instant queuedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    // ---- Worker lease fields -------------------------------------------------
    @Column(name = "worker_id", length = 100)
    private String workerId;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    /**
     * Monotonically incrementing token.
     * Incremented by the lease claimer (worker) and the Lease Reaper.
     * Any write-back WHERE id=? AND fencing_token != currentToken is safely rejected.
     */
    @Column(name = "fencing_token", nullable = false)
    @Builder.Default
    private long fencingToken = 0L;

    // ---- Outcome ------------------------------------------------------------
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_summary", columnDefinition = "jsonb")
    private String resultSummary;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Version
    @Column(nullable = false)
    private long version;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
