package com.taskforge.controlplane.domain.statemachine;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.controlplane.exception.IllegalStateTransitionException;
import org.junit.jupiter.api.Test;

class ExecutionStateMachineTest {

    private final ExecutionStateMachine stateMachine = new ExecutionStateMachine();

    @Test
    void permitsDefinedExecutionTransitions() {
        assertThatCode(() -> stateMachine.validateTransition(ExecutionStatus.SCHEDULED, ExecutionStatus.QUEUED))
                .doesNotThrowAnyException();
        assertThatCode(() -> stateMachine.validateTransition(ExecutionStatus.RUNNING, ExecutionStatus.RETRY_WAITING))
                .doesNotThrowAnyException();
        assertThatCode(() -> stateMachine.validateTransition(ExecutionStatus.FAILED, ExecutionStatus.DEAD_LETTER))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsTransitionsFromTerminalStates() {
        assertThatThrownBy(() -> stateMachine.validateTransition(ExecutionStatus.COMPLETED, ExecutionStatus.RUNNING))
                .isInstanceOf(IllegalStateTransitionException.class);
        assertThatThrownBy(() -> stateMachine.validateTransition(ExecutionStatus.CANCELLED, ExecutionStatus.QUEUED))
                .isInstanceOf(IllegalStateTransitionException.class);
    }
}
