package com.taskforge.controlplane.domain.statemachine;

import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.controlplane.exception.IllegalStateTransitionException;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * ExecutionStateMachine enforces the allowed state transitions for a JobExecution.
 *
 * WHY THIS EXISTS:
 * Without explicit transition rules, any code could move a job from any state to any other state.
 * That leads to data corruption — e.g., re-running a COMPLETED job or marking a CANCELLED job as
 * COMPLETED. This service is the single source of truth for what transitions are legal.
 *
 * DESIGN:
 * We use a static map (built once at startup) rather than if/else chains. Each entry says:
 * "From state X, you are allowed to go to states {Y, Z, ...}". If a requested transition is not
 * in that set, we throw IllegalStateTransitionException immediately — no DB change happens.
 *
 * LIFECYCLE OVERVIEW:
 *
 *   SCHEDULED ──► QUEUED ──► RUNNING ──► COMPLETED  (terminal)
 *       │             │          │
 *       │             │          ├──► RETRY_WAITING ──► QUEUED (back into queue)
 *       │             │          │                  └──► CANCELLED (terminal)
 *       │             │          ├──► FAILED ──► DEAD_LETTER (terminal)
 *       │             │          └──► CANCELLED (terminal)
 *       │             └──────────────► CANCELLED (terminal)
 *       └────────────────────────────► CANCELLED (terminal)
 */
@Service
public class ExecutionStateMachine {

    /**
     * Defines which target states are reachable from each source state.
     * Terminal states map to an empty set (no further transitions allowed).
     */
    private static final Map<ExecutionStatus, Set<ExecutionStatus>> VALID_TRANSITIONS;

    static {
        VALID_TRANSITIONS = new EnumMap<>(ExecutionStatus.class);

        // A newly scheduled execution can be picked up for queuing or cancelled before it runs.
        VALID_TRANSITIONS.put(ExecutionStatus.SCHEDULED,
                EnumSet.of(ExecutionStatus.QUEUED, ExecutionStatus.CANCELLED));

        // A queued execution starts running or is cancelled (e.g. user cancels while it waits).
        VALID_TRANSITIONS.put(ExecutionStatus.QUEUED,
                EnumSet.of(ExecutionStatus.RUNNING, ExecutionStatus.CANCELLED));

        // A running execution can finish normally, need a retry, fail permanently, or be cancelled.
        VALID_TRANSITIONS.put(ExecutionStatus.RUNNING,
                EnumSet.of(ExecutionStatus.COMPLETED,
                        ExecutionStatus.RETRY_WAITING,
                        ExecutionStatus.FAILED,
                        ExecutionStatus.CANCELLED));

        // A retry-waiting execution re-enters the queue when its delay expires, or is cancelled.
        VALID_TRANSITIONS.put(ExecutionStatus.RETRY_WAITING,
                EnumSet.of(ExecutionStatus.QUEUED, ExecutionStatus.CANCELLED));

        // A failed execution (retries exhausted) moves to dead-letter for manual inspection/replay.
        VALID_TRANSITIONS.put(ExecutionStatus.FAILED,
                EnumSet.of(ExecutionStatus.DEAD_LETTER));

        // Terminal states — no further transitions are allowed.
        VALID_TRANSITIONS.put(ExecutionStatus.COMPLETED, EnumSet.noneOf(ExecutionStatus.class));
        VALID_TRANSITIONS.put(ExecutionStatus.DEAD_LETTER, EnumSet.noneOf(ExecutionStatus.class));
        VALID_TRANSITIONS.put(ExecutionStatus.CANCELLED, EnumSet.noneOf(ExecutionStatus.class));
    }

    /**
     * Validates that moving from {@code current} to {@code next} is a legal transition.
     *
     * @param current the execution's current status
     * @param next    the desired target status
     * @throws IllegalStateTransitionException if the transition is not allowed
     */
    public void validateTransition(ExecutionStatus current, ExecutionStatus next) {
        Set<ExecutionStatus> allowed = VALID_TRANSITIONS.get(current);
        if (allowed == null || !allowed.contains(next)) {
            throw new IllegalStateTransitionException(current, next);
        }
    }

    /**
     * Returns true if the given status is a terminal state — one from which no further
     * transitions are possible. Terminal executions are immutable records.
     *
     * @param status the status to check
     * @return true if terminal
     */
    public boolean isTerminal(ExecutionStatus status) {
        Set<ExecutionStatus> allowed = VALID_TRANSITIONS.get(status);
        return allowed != null && allowed.isEmpty();
    }
}
