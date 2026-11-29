package com.taskforge.common.model;

/**
 * Describes what event caused a {@code JobExecution} to be created.
 */
public enum TriggerType {
    /** Created by the automatic scheduler loop. */
    SCHEDULED,
    /** Triggered manually by a user via the API. */
    MANUAL,
    /** Created automatically as a retry after a failed attempt. */
    RETRY,
    /** Replayed by an operator from the Dead-Letter Queue. */
    DLQ_REPLAY
}
