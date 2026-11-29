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
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Historical heartbeat record emitted by a {@link WorkerNode}.
 * Used for liveness analysis and capacity-utilisation dashboards.
 */
@Entity
@Table(name = "worker_heartbeats")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkerHeartbeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false, updatable = false)
    private WorkerNode worker;

    @Column(name = "active_executions", nullable = false)
    private int activeExecutions;

    @Column(name = "beat_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant beatAt = Instant.now();
}
