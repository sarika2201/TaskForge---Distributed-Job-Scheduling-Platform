package com.taskforge.controlplane.scheduler;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized configuration for the PostgreSQL-backed scheduling engine.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "taskforge.scheduler")
public class SchedulerProperties {

    /** Whether background scheduler polling is active. */
    private boolean enabled = true;

    /** Delay in milliseconds between scheduler polling cycles. */
    private long pollIntervalMs = 1000L;

    /** Maximum number of due jobs (or retries) claimed in a single short transaction. */
    private int batchSize = 50;

    /** Policy for advancing nextRunAt when a scheduled window was missed. */
    private MissedWindowPolicy missedWindowPolicy = MissedWindowPolicy.FIRE_ONCE_AND_ADVANCE;
}
