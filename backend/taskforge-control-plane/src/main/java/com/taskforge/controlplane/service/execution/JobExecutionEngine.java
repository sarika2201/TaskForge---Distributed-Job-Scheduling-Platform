package com.taskforge.controlplane.service.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.common.model.LogLevel;
import com.taskforge.controlplane.domain.statemachine.ExecutionStateMachine;
import com.taskforge.controlplane.entity.ExecutionLog;
import com.taskforge.controlplane.entity.JobExecution;
import com.taskforge.controlplane.repository.ExecutionLogRepository;
import com.taskforge.controlplane.repository.JobExecutionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Runs registered handlers with bounded timeouts and persists every terminal outcome. */
@Service
public class JobExecutionEngine implements AutoCloseable {
    private final JobExecutionRepository executions;
    private final ExecutionLogRepository logs;
    private final JobExecutionHandlerRegistry handlers;
    private final ExecutionStateMachine states;
    private final ObjectMapper mapper;
    private final Clock clock = Clock.systemUTC();
    private final ExecutorService pool = Executors.newFixedThreadPool(Math.max(2, Runtime.getRuntime().availableProcessors()));
    private final Map<UUID, Future<?>> running = new ConcurrentHashMap<>();

    public JobExecutionEngine(JobExecutionRepository executions, ExecutionLogRepository logs,
            JobExecutionHandlerRegistry handlers, ExecutionStateMachine states, ObjectMapper mapper) {
        this.executions = executions; this.logs = logs; this.handlers = handlers; this.states = states; this.mapper = mapper;
    }

    @Transactional
    public JobExecution execute(UUID id) {
        JobExecution execution = executions.findById(id).orElseThrow(() -> new IllegalArgumentException("Execution not found: " + id));
        // Kafka delivery is at least once. Ignore duplicate dispatches after a claim or completion.
        if (execution.getStatus() != ExecutionStatus.QUEUED) return execution;
        states.validateTransition(execution.getStatus(), ExecutionStatus.RUNNING);
        Instant started = Instant.now(clock);
        execution.setStatus(ExecutionStatus.RUNNING);
        execution.setStartedAt(started);
        execution.setAttemptCount(execution.getAttemptCount() + 1);
        executions.save(execution);
        append(execution, LogLevel.INFO, "Execution started");
        int timeout = execution.getJob().getRetryPolicy().getTimeoutSeconds();
        Future<JsonNode> future = pool.submit(() -> handlers.get(execution.getJob().getJobType())
                .execute(mapper.readTree(execution.getJob().getPayload())));
        running.put(id, future);
        try {
            JsonNode result = future.get(timeout, TimeUnit.SECONDS);
            if (execution.getStatus() == ExecutionStatus.CANCELLED) return execution;
            execution.setResultSummary(mapper.writeValueAsString(result));
            transition(execution, ExecutionStatus.COMPLETED);
            append(execution, LogLevel.INFO, "Execution completed");
        } catch (TimeoutException ex) {
            future.cancel(true);
            execution.setErrorCode("TIMEOUT"); execution.setErrorMessage("Execution exceeded its configured timeout");
            transition(execution, ExecutionStatus.FAILED);
            append(execution, LogLevel.ERROR, "Execution timed out");
        } catch (InterruptedException ex) {
            future.cancel(true); Thread.currentThread().interrupt();
            execution.setErrorCode("INTERRUPTED"); execution.setErrorMessage("Execution was interrupted");
            if (execution.getStatus() != ExecutionStatus.CANCELLED) transition(execution, ExecutionStatus.FAILED);
        } catch (CancellationException ex) {
            // A cancellation request already persisted the terminal state.
            if (execution.getStatus() != ExecutionStatus.CANCELLED) {
                execution.setErrorCode("CANCELLED"); execution.setErrorMessage("Execution was cancelled");
                transition(execution, ExecutionStatus.CANCELLED);
            }
        } catch (ExecutionException | java.io.IOException | IllegalArgumentException ex) {
            Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
            execution.setErrorCode("HANDLER_ERROR"); execution.setErrorMessage(safeMessage(cause));
            if (execution.getStatus() != ExecutionStatus.CANCELLED) {
                transition(execution, ExecutionStatus.FAILED);
                append(execution, LogLevel.ERROR, "Execution failed: " + safeMessage(cause));
            }
        } finally {
            running.remove(id);
            execution.setDurationMs(Duration.between(started, Instant.now(clock)).toMillis());
            executions.save(execution);
        }
        return execution;
    }

    @Transactional
    public JobExecution cancel(UUID id) {
        JobExecution execution = executions.findById(id).orElseThrow(() -> new IllegalArgumentException("Execution not found: " + id));
        states.validateTransition(execution.getStatus(), ExecutionStatus.CANCELLED);
        Future<?> future = running.get(id);
        if (future != null) future.cancel(true);
        execution.setStatus(ExecutionStatus.CANCELLED);
        execution.setCompletedAt(Instant.now(clock));
        append(execution, LogLevel.WARN, "Execution cancelled");
        return executions.save(execution);
    }

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<JobExecution> history(UUID jobId, org.springframework.data.domain.Pageable pageable) {
        return executions.findByJobId(jobId, pageable);
    }

    @Transactional(readOnly = true)
    public java.util.List<ExecutionLog> logs(UUID executionId) {
        return logs.findByExecutionIdOrderByLoggedAtAsc(executionId);
    }

    private void transition(JobExecution execution, ExecutionStatus status) {
        states.validateTransition(execution.getStatus(), status);
        execution.setStatus(status); execution.setCompletedAt(Instant.now(clock));
    }
    private void append(JobExecution execution, LogLevel level, String message) {
        logs.save(ExecutionLog.builder().execution(execution).attemptNumber(execution.getAttemptCount()).logLevel(level).message(message).build());
    }
    private String safeMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) return error.getClass().getSimpleName();
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }
    @Override public void close() { pool.shutdownNow(); }
}
