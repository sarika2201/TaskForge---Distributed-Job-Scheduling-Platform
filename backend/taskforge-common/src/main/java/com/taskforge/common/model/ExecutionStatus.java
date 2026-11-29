package com.taskforge.common.model;

/**
 * Lifecycle states of a concrete job execution instance.
 *
 * <p>Valid transitions (enforced by {@code ExecutionStateMachine}):
 * <pre>
 * SCHEDULED  → QUEUED, CANCELLED
 * QUEUED     → RUNNING, CANCELLED
 * RUNNING    → COMPLETED, RETRY_WAITING, FAILED, CANCELLED
 * RETRY_WAITING → QUEUED, CANCELLED
 * FAILED     → DEAD_LETTER
 * COMPLETED, DEAD_LETTER, CANCELLED → (terminal)
 * </pre>
 */
public enum ExecutionStatus {
    /** Created; waiting for the scheduler to dispatch it into the outbox. */
    SCHEDULED,
    /** Outbox-dispatched; Kafka message published, waiting for a worker to claim. */
    QUEUED,
    /** Worker has acquired an exclusive lease and is executing the handler. */
    RUNNING,
    /** Handler succeeded; execution is complete. Terminal. */
    COMPLETED,
    /** Handler failed on this attempt; retry delay is active. */
    RETRY_WAITING,
    /** All retry attempts are exhausted and the execution has permanently failed. Terminal (until DLQ replay). */
    FAILED,
    /** Moved to the Dead-Letter Queue. Terminal until replayed by an operator. */
    DEAD_LETTER,
    /** User-requested cancellation accepted. Terminal. */
    CANCELLED
}
