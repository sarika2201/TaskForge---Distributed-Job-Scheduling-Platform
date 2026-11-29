package com.taskforge.controlplane.exception;

import com.taskforge.common.model.ExecutionStatus;

/**
 * Thrown when a job execution's status is asked to transition to a state
 * that is not allowed from its current state.
 *
 * Example: trying to move a COMPLETED execution back to RUNNING is illegal —
 * this exception communicates that clearly and prevents corrupt state.
 */
public class IllegalStateTransitionException extends RuntimeException {

    private final ExecutionStatus from;
    private final ExecutionStatus to;

    public IllegalStateTransitionException(ExecutionStatus from, ExecutionStatus to) {
        super("Invalid execution state transition: " + from + " -> " + to);
        this.from = from;
        this.to = to;
    }

    public ExecutionStatus getFrom() {
        return from;
    }

    public ExecutionStatus getTo() {
        return to;
    }
}
