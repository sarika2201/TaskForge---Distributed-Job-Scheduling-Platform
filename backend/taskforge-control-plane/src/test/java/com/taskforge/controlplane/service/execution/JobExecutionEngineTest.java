package com.taskforge.controlplane.service.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.TriggerType;
import com.taskforge.controlplane.domain.statemachine.ExecutionStateMachine;
import com.taskforge.controlplane.entity.Job;
import com.taskforge.controlplane.entity.JobExecution;
import com.taskforge.controlplane.entity.embedded.RetryPolicy;
import com.taskforge.controlplane.repository.ExecutionLogRepository;
import com.taskforge.controlplane.repository.JobExecutionRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class JobExecutionEngineTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void persistsSuccessfulResultAndDuration() throws Exception {
        JobExecution execution = execution(JobType.DATA_PROCESSING, "{\"operation\":\"COUNT\",\"values\":[1,2]}", 2);
        JobExecutionRepository repository = mock(JobExecutionRepository.class);
        ExecutionLogRepository logs = mock(ExecutionLogRepository.class);
        when(repository.findById(execution.getId())).thenReturn(Optional.of(execution));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        JobExecutionEngine engine = engine(repository, logs, (p) -> mapper.readTree("{\"count\":2}"));
        try {
            JobExecution result = engine.execute(execution.getId());
            assertThat(result.getStatus()).isEqualTo(ExecutionStatus.COMPLETED);
            assertThat(mapper.readTree(result.getResultSummary()).get("count").asInt()).isEqualTo(2);
            assertThat(result.getDurationMs()).isNotNull();
        } finally { engine.close(); }
    }

    @Test
    void recordsHandlerFailure() throws Exception {
        JobExecution execution = execution(JobType.DATA_PROCESSING, "{}", 2);
        JobExecutionRepository repository = mock(JobExecutionRepository.class);
        when(repository.findById(execution.getId())).thenReturn(Optional.of(execution));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        JobExecutionEngine engine = engine(repository, mock(ExecutionLogRepository.class), p -> { throw new IllegalArgumentException("bad input"); });
        try {
            JobExecution result = engine.execute(execution.getId());
            assertThat(result.getStatus()).isEqualTo(ExecutionStatus.FAILED);
            assertThat(result.getErrorCode()).isEqualTo("HANDLER_ERROR");
        } finally { engine.close(); }
    }

    @Test
    void timesOutAndCancelsHandler() throws Exception {
        JobExecution execution = execution(JobType.DATA_PROCESSING, "{}", 1);
        JobExecutionRepository repository = mock(JobExecutionRepository.class);
        when(repository.findById(execution.getId())).thenReturn(Optional.of(execution));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        JobExecutionEngine engine = engine(repository, mock(ExecutionLogRepository.class), p -> { Thread.sleep(5000); return mapper.getNodeFactory().nullNode(); });
        try {
            JobExecution result = engine.execute(execution.getId());
            assertThat(result.getStatus()).isEqualTo(ExecutionStatus.FAILED);
            assertThat(result.getErrorCode()).isEqualTo("TIMEOUT");
        } finally { engine.close(); }
    }

    @Test
    void recordsCancellationOfRunningHandler() throws Exception {
        JobExecution execution = execution(JobType.DATA_PROCESSING, "{}", 5);
        JobExecutionRepository repository = mock(JobExecutionRepository.class);
        when(repository.findById(execution.getId())).thenReturn(Optional.of(execution));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        CountDownLatch started = new CountDownLatch(1);
        JobExecutionEngine engine = engine(repository, mock(ExecutionLogRepository.class), p -> {
            started.countDown(); Thread.sleep(5000); return mapper.getNodeFactory().nullNode();
        });
        var caller = new Thread(() -> engine.execute(execution.getId()));
        try {
            caller.start();
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            JobExecution result = engine.cancel(execution.getId());
            caller.join(2000);
            assertThat(result.getStatus()).isEqualTo(ExecutionStatus.CANCELLED);
            assertThat(execution.getStatus()).isEqualTo(ExecutionStatus.CANCELLED);
        } finally { engine.close(); }
    }

    private JobExecutionEngine engine(JobExecutionRepository repo, ExecutionLogRepository logs, TestAction action) {
        JobExecutionHandler handler = new JobExecutionHandler() {
            public JobType jobType() { return JobType.DATA_PROCESSING; }
            public JsonNode execute(JsonNode payload) throws Exception { return action.run(payload); }
        };
        JobExecutionHandlerRegistry registry = new JobExecutionHandlerRegistry(List.of(handler));
        return new JobExecutionEngine(repo, logs, registry, new ExecutionStateMachine(), mapper);
    }

    @FunctionalInterface
    private interface TestAction { JsonNode run(JsonNode payload) throws Exception; }

    private JobExecution execution(JobType type, String payload, int timeout) {
        Job job = Job.builder().jobType(type).payload(payload).retryPolicy(RetryPolicy.builder().timeoutSeconds(timeout).build()).build();
        return JobExecution.builder().id(UUID.randomUUID()).job(job).status(ExecutionStatus.QUEUED)
                .priority(JobPriority.NORMAL).triggerType(TriggerType.MANUAL).idempotencyKey(UUID.randomUUID().toString())
                .scheduledAt(Instant.now()).maxRetries(0).attemptCount(0).build();
    }
}
