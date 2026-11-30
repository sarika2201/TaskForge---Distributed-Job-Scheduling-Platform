package com.taskforge.worker.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import com.taskforge.worker.kafka.ExecutionEventValidator;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Claims queued execution rows and persists handler outcomes using fencing tokens. */
@Slf4j
@Service
public class WorkerExecutionProcessor implements AutoCloseable {
    private final JdbcTemplate jdbc;
    private final ExecutionEventValidator validator;
    private final WorkerJobHandlerRegistry handlers;
    private final ObjectMapper mapper;
    private final String workerId;
    private final ExecutorService pool;
    private final Semaphore executionSlots;
    private final AtomicInteger activeExecutions = new AtomicInteger();
    private final AtomicBoolean draining = new AtomicBoolean();

    public WorkerExecutionProcessor(JdbcTemplate jdbc, ExecutionEventValidator validator,
            WorkerJobHandlerRegistry handlers, ObjectMapper mapper,
            @Value("${taskforge.worker.id:${HOSTNAME:worker-local}}") String workerId,
            @Value("${taskforge.worker.concurrency:3}") int concurrency) {
        this.jdbc = jdbc; this.validator = validator; this.handlers = handlers; this.mapper = mapper;
        this.workerId = workerId;
        int slots = Math.max(1, concurrency);
        this.pool = Executors.newFixedThreadPool(slots);
        this.executionSlots = new Semaphore(slots);
    }

    public void process(ExecutionDispatchedEvent event) throws Exception {
        if (draining.get()) throw new IllegalStateException("Worker is draining and no longer accepting execution events");
        JsonNode payload = validator.validate(event);
        while (!executionSlots.tryAcquire(250, TimeUnit.MILLISECONDS)) {
            if (draining.get()) throw new IllegalStateException("Worker is draining and no longer accepting execution events");
        }
        try {
            processClaimed(event, payload);
        } finally {
            executionSlots.release();
        }
    }

    private void processClaimed(ExecutionDispatchedEvent event, JsonNode payload) throws Exception {
        UUID executionId = event.executionId();
        int claimed = jdbc.update("UPDATE job_executions SET status='RUNNING', started_at=NOW(), "
                        + "attempt_count=attempt_count+1, worker_id=?, lease_expires_at=NOW() + (? * INTERVAL '1 second'), "
                        + "fencing_token=fencing_token+1, version=version+1, updated_at=NOW() "
                        + "WHERE id=? AND (status='QUEUED' OR (status='RUNNING' AND lease_expires_at < NOW()))",
                workerId, event.timeoutSeconds() + 30, executionId);
        if (claimed == 0) {
            var statuses = jdbc.queryForList("SELECT status FROM job_executions WHERE id=?", String.class, executionId);
            if (!statuses.isEmpty() && "RUNNING".equals(statuses.getFirst())) {
                // A previous worker may have committed its claim but crashed before acknowledging.
                // Acknowledge this duplicate; the control-plane lease reaper will dispatch a fresh event.
                log.debug("Execution {} still has an active lease; recovery is delegated to lease reaper", executionId);
                return;
            }
            log.debug("Ignoring duplicate or already claimed execution {}", executionId);
            return;
        }

        long fencingToken = jdbc.queryForObject("SELECT fencing_token FROM job_executions WHERE id=? AND worker_id=?",
                Long.class, executionId, workerId);
        int attempt = jdbc.queryForObject("SELECT attempt_count FROM job_executions WHERE id=?", Integer.class, executionId);
        logLine(executionId, attempt, "INFO", "Execution started");
        Instant started = Instant.now();
        Future<String> task = pool.submit(() -> {
            activeExecutions.incrementAndGet();
            try { return mapper.writeValueAsString(handlers.execute(event.jobType(), payload)); }
            finally { activeExecutions.decrementAndGet(); }
        });
        try {
            String result = task.get(event.timeoutSeconds(), TimeUnit.SECONDS);
            jdbc.update("UPDATE job_executions SET status='COMPLETED', result_summary=?::jsonb, completed_at=NOW(), "
                            + "duration_ms=?, lease_expires_at=NULL, version=version+1, updated_at=NOW() "
                            + "WHERE id=? AND status='RUNNING' AND worker_id=? AND fencing_token=?",
                    result, Duration.between(started, Instant.now()).toMillis(), executionId, workerId, fencingToken);
            logLine(executionId, attempt, "INFO", "Execution completed");
        } catch (TimeoutException ex) {
            task.cancel(true);
            finishFailure(executionId, fencingToken, attempt, started, "TIMEOUT", "Execution exceeded its configured timeout");
        } catch (InterruptedException ex) {
            task.cancel(true); Thread.currentThread().interrupt();
            throw ex;
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            String message = safeMessage(cause);
            finishFailure(executionId, fencingToken, attempt, started, "HANDLER_ERROR", message);
        }
    }

    private void finishFailure(UUID id, long token, int attempt, Instant started, String code, String message) {
        jdbc.update("UPDATE job_executions SET status=CASE WHEN attempt_count <= max_retries THEN 'RETRY_WAITING' ELSE 'FAILED' END, "
                        + "next_retry_at=CASE WHEN attempt_count <= max_retries THEN NOW() + (LEAST(300, POWER(2, GREATEST(0, attempt_count-1))) * INTERVAL '1 second') ELSE NULL END, "
                        + "error_code=?, error_message=?, completed_at=CASE WHEN attempt_count > max_retries THEN NOW() ELSE NULL END, "
                        + "duration_ms=?, lease_expires_at=NULL, version=version+1, updated_at=NOW() "
                        + "WHERE id=? AND status='RUNNING' AND worker_id=? AND fencing_token=?",
                code, message, Duration.between(started, Instant.now()).toMillis(), id, workerId, token);
        logLine(id, attempt, "ERROR", message);
    }

    private void logLine(UUID id, int attempt, String level, String message) {
        jdbc.update("INSERT INTO execution_logs(execution_id, attempt_number, log_level, message, logged_at) VALUES (?, ?, ?, ?, NOW())",
                id, attempt, level, message);
    }
    private String safeMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) return error.getClass().getSimpleName();
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }
    public int activeExecutionCount() { return activeExecutions.get(); }
    public void beginDraining() { draining.set(true); }

    @Override public void close() {
        draining.set(true);
        pool.shutdown();
        try {
            if (!pool.awaitTermination(25, TimeUnit.SECONDS)) pool.shutdownNow();
        } catch (InterruptedException ex) {
            pool.shutdownNow(); Thread.currentThread().interrupt();
        }
    }
}
