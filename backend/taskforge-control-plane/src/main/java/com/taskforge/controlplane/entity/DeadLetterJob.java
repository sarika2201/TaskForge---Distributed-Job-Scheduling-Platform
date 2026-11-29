package com.taskforge.controlplane.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Dead-Letter Queue record created when a {@link JobExecution} exhausts all retry attempts
 * or encounters a non-retryable failure.
 *
 * <p>DLQ entries are immutable after creation (except for the replay fields updated when
 * an operator replays the entry via {@code POST /api/v1/dlq/{id}/replay}).
 */
@Entity
@Table(name = "dead_letter_jobs")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeadLetterJob {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "execution_id", nullable = false, unique = true, updatable = false)
    private JobExecution execution;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false, updatable = false)
    private Job job;

    @Column(name = "failure_reason", nullable = false, columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "last_error_code", length = 64)
    private String lastErrorCode;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    /** Point-in-time snapshot of the job payload at failure time. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload_snapshot", nullable = false, columnDefinition = "jsonb")
    private String payloadSnapshot;

    @Column(nullable = false)
    @Builder.Default
    private boolean replayed = false;

    @Column(name = "replayed_at")
    private Instant replayedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replayed_by")
    private User replayedBy;

    @Column(name = "replayed_execution_id")
    private UUID replayedExecutionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
