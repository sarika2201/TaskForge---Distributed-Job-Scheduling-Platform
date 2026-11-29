package com.taskforge.common.model;

/**
 * Lifecycle states of a concrete job execution instance.
 */
public enum ExecutionStatus {
    PENDING,
    QUEUED,
    RUNNING,
    SUCCEEDED,
    RETRY_SCHEDULED,
    DEAD_LETTERED,
    CANCELLED
}
