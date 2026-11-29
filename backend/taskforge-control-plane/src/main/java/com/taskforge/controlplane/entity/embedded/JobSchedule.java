package com.taskforge.controlplane.entity.embedded;

import com.taskforge.common.model.ScheduleType;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Embedded scheduling configuration for a {@link com.taskforge.controlplane.entity.Job}.
 *
 * <p>Stored as columns on the {@code jobs} table (1:1 relationship, avoids a join on
 * every scheduler tick). Design rationale: see docs/TECHNICAL_DECISIONS.md § TD-06.
 */
@Embeddable
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobSchedule {

    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_type", nullable = false, length = 20)
    private ScheduleType scheduleType;

    /** Required when scheduleType = CRON. Standard cron expression (5 or 6 fields). */
    @Column(name = "cron_expression", length = 100)
    private String cronExpression;

    /** Required when scheduleType = INTERVAL. Positive integer in seconds. */
    @Column(name = "interval_seconds")
    private Integer intervalSeconds;

    @Column(name = "timezone", nullable = false, length = 64)
    @Builder.Default
    private String timezone = "UTC";

    /** Next computed fire time (maintained by the scheduler in Phase 3). */
    @Column(name = "next_run_at")
    private Instant nextRunAt;
}
