package com.taskforge.worker.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobType;
import com.taskforge.worker.kafka.ExecutionEventValidator;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WorkerExecutionContractTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final WorkerJobHandlerRegistry registry = new WorkerJobHandlerRegistry();
    private final ExecutionEventValidator validator = new ExecutionEventValidator(mapper);

    @Test
    void validatesAndProcessesPredefinedDataOperation() throws Exception {
        var payload = mapper.readTree("{\"operation\":\"SUM\",\"values\":[2,3.5]}");
        var result = registry.execute(JobType.DATA_PROCESSING, payload);
        assertThat(result.get("value").asDouble()).isEqualTo(5.5);
    }

    @Test
    void rejectsPayloadsThatCouldSelectArbitraryOperations() throws Exception {
        var payload = mapper.readTree("{\"operation\":\"SHELL\",\"values\":[]}");
        assertThatThrownBy(() -> registry.execute(JobType.DATA_PROCESSING, payload))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registry.execute(JobType.NOOP_TEST, payload))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMalformedEventEnvelopeAndNonObjectPayload() {
        ExecutionDispatchedEvent invalid = new ExecutionDispatchedEvent(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), JobType.REPORT_GENERATION, JobPriority.NORMAL, 0, 5, "[]", Instant.now());
        assertThatThrownBy(() -> validator.validate(invalid)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validatesEventPayloadBeforeExecution() throws Exception {
        ExecutionDispatchedEvent valid = new ExecutionDispatchedEvent(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), JobType.DATA_PROCESSING, JobPriority.LOW, 0, 5,
                "{\"operation\":\"COUNT\",\"values\":[1]}", Instant.now());
        assertThat(validator.validate(valid).get("values").size()).isEqualTo(1);
    }
}
