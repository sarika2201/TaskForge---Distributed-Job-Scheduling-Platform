package com.taskforge.controlplane.entity;

import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.controlplane.entity.embedded.JobSchedule;
import com.taskforge.controlplane.entity.embedded.RetryPolicy;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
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
 * A job definition that describes WHAT should run and WHEN it should run.
 *
 * <p>Schedule configuration ({@link JobSchedule}) and retry policy ({@link RetryPolicy})
 * are stored as embedded columns on this table to avoid a join on every scheduler tick.
 *
 * <p>The {@code version} field provides optimistic locking so concurrent Control-Plane
 * replicas cannot silently overwrite each other's updates.
 */
@Entity
@Table(name = "jobs")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Job {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "job_type", nullable = false, length = 50)
    private JobType jobType;

    /**
     * Handler-specific configuration as JSONB.
     * Service layer is responsible for Jackson serialisation / deserialisation.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    @Builder.Default
    private String payload = "{}";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    @Builder.Default
    private JobPriority priority = JobPriority.NORMAL;

    /** Schedule config embedded as columns on this table. */
    @Embedded
    private JobSchedule schedule;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private JobStatus status = JobStatus.ACTIVE;

    /** Retry policy embedded as columns on this table. */
    @Embedded
    private RetryPolicy retryPolicy;

    /** Optional client-supplied deduplication key scoped to the creating user. */
    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    /**
     * Owning user. Loaded lazily — always use a DTO when you need this in an API response
     * to avoid N+1 queries.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false, updatable = false)
    private User createdBy;

    /** Hibernate optimistic locking. Incremented on every UPDATE. */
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
