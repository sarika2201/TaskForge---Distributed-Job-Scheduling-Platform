package com.taskforge.controlplane.scheduler;

/**
 * Policy applied when a recurring or cron job's {@code nextRunAt} is in the past
 * (for example, after scheduler downtime).
 */
public enum MissedWindowPolicy {
    /**
     * Fire once for the missed window and advance {@code nextRunAt} strictly past the current time,
     * preventing thundering-herd backfill storms.
     */
    FIRE_ONCE_AND_ADVANCE,

    /**
     * Advance {@code nextRunAt} relative to the previous scheduled slot, catching up one slot per tick.
     */
    CATCH_UP_SEQUENTIAL
}
