package com.taskforge.controlplane.entity;

import com.taskforge.common.model.WorkerStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Registered TaskForge worker node.
 *
 * <p>Worker nodes self-register on startup and update {@code lastHeartbeatAt}
 * via Redis (fast path) and this table (durable path) on a periodic timer.
 * The Control Plane uses {@code lastHeartbeatAt} to determine whether a node
 * is alive (e.g., {@code lastHeartbeatAt > NOW() - lease_ttl}).
 *
 * <p>No {@code @Version} here because worker heartbeat updates use direct SQL
 * rather than Hibernate-managed optimistic locking.
 */
@Entity
@Table(name = "worker_nodes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkerNode {

    /** Stable identifier set by the worker on startup (e.g. {@code worker-local-1}). */
    @Id
    @Column(name = "worker_id", length = 100)
    private String workerId;

    @Column(nullable = false, length = 255)
    private String hostname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private WorkerStatus status = WorkerStatus.UP;

    @Column(name = "concurrency_limit", nullable = false)
    @Builder.Default
    private int concurrencyLimit = 10;

    @Column(name = "active_executions", nullable = false)
    @Builder.Default
    private int activeExecutions = 0;

    /**
     * JSON array of allow-listed {@link com.taskforge.common.model.JobType} names
     * this worker handles (e.g. {@code ["HTTP_WEBHOOK","NOOP_TEST"]}).
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "supported_job_types", nullable = false, columnDefinition = "jsonb")
    @Builder.Default
    private String supportedJobTypes = "[]";

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    @Column(name = "registered_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant registeredAt = Instant.now();
}
