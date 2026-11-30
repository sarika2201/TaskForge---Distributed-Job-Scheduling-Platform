package com.taskforge.controlplane.scheduler;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.constant.KafkaTopics;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.OutboxEventStatus;
import com.taskforge.common.model.ScheduleType;
import com.taskforge.common.model.TriggerType;
import com.taskforge.controlplane.domain.statemachine.ExecutionStateMachine;
import com.taskforge.controlplane.entity.Job;
import com.taskforge.controlplane.entity.JobExecution;
import com.taskforge.controlplane.entity.DeadLetterJob;
import com.taskforge.controlplane.entity.OutboxEvent;
import com.taskforge.controlplane.repository.JobExecutionRepository;
import com.taskforge.controlplane.repository.JobRepository;
import com.taskforge.controlplane.repository.OutboxEventRepository;
import com.taskforge.controlplane.repository.DeadLetterJobRepository;
import com.taskforge.controlplane.service.job.ScheduleCalculator;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core PostgreSQL-backed scheduling engine.
 *
 * <p>Each method runs a short, bounded ACID transaction using {@code FOR UPDATE SKIP LOCKED}
 * so multiple Control-Plane replicas never claim the same due job or retry execution.
 * No external network I/O (Kafka/Redis/HTTP) is performed inside the transaction; instead,
 * {@link OutboxEvent} rows are persisted atomically for asynchronous relay.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SchedulerEngineService {

    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final DeadLetterJobRepository deadLetterJobRepository;
    private final ScheduleCalculator scheduleCalculator;
    private final ExecutionStateMachine executionStateMachine;
    private final SchedulerProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock = Clock.systemUTC();

    /**
     * Claims a bounded batch of due ACTIVE jobs, creates unique QUEUED executions + Outbox events,
     * and advances each job's {@code nextRunAt} (or marks ONCE jobs COMPLETED).
     *
     * @return number of due jobs claimed in this transaction
     */
    @Transactional
    public int claimAndDispatchDueJobs() {
        Instant now = Instant.now(clock);
        List<Job> dueJobs = jobRepository.claimDueJobs(now, properties.getBatchSize());
        if (dueJobs.isEmpty()) {
            return 0;
        }

        for (Job job : dueJobs) {
            dispatchSingleDueJob(job, now);
        }
        return dueJobs.size();
    }

    /**
     * Claims a bounded batch of due RETRY_WAITING executions, transitions them to QUEUED,
     * and writes Outbox dispatch events in the same transaction.
     *
     * @return number of retry executions promoted in this transaction
     */
    @Transactional
    public int claimAndPromoteDueRetries() {
        Instant now = Instant.now(clock);
        List<JobExecution> dueRetries = jobExecutionRepository.claimDueRetries(now, properties.getBatchSize());
        if (dueRetries.isEmpty()) {
            return 0;
        }

        for (JobExecution execution : dueRetries) {
            executionStateMachine.validateTransition(execution.getStatus(), ExecutionStatus.QUEUED);
            execution.setStatus(ExecutionStatus.QUEUED);
            execution.setQueuedAt(now);
            execution.setNextRetryAt(null);
            JobExecution saved = jobExecutionRepository.save(execution);

            Job job = saved.getJob();
            writeOutboxDispatchEvent(saved, job, now);
        }
        return dueRetries.size();
    }

    /** Reclaims executions abandoned by workers that stopped before acknowledging Kafka. */
    @Transactional
    public int reclaimExpiredWorkerLeases() {
        Instant now = Instant.now(clock);
        List<JobExecution> expired = jobExecutionRepository.claimExpiredLeases(now, properties.getBatchSize());
        for (JobExecution execution : expired) {
            execution.setErrorCode("WORKER_LEASE_EXPIRED");
            execution.setErrorMessage("Worker lease expired before the execution was completed");
            execution.setWorkerId(null);
            execution.setLeaseExpiresAt(null);
            if (execution.getAttemptCount() <= execution.getMaxRetries()) {
                executionStateMachine.validateTransition(execution.getStatus(), ExecutionStatus.RETRY_WAITING);
                execution.setStatus(ExecutionStatus.RETRY_WAITING);
                execution.setNextRetryAt(now.plusSeconds(1));
            } else {
                executionStateMachine.validateTransition(execution.getStatus(), ExecutionStatus.FAILED);
                execution.setStatus(ExecutionStatus.FAILED);
                executionStateMachine.validateTransition(ExecutionStatus.FAILED, ExecutionStatus.DEAD_LETTER);
                execution.setStatus(ExecutionStatus.DEAD_LETTER);
                execution.setCompletedAt(now);
                deadLetterJobRepository.save(DeadLetterJob.builder()
                        .execution(execution)
                        .job(execution.getJob())
                        .failureReason(execution.getErrorMessage())
                        .lastErrorCode(execution.getErrorCode())
                        .attemptCount(execution.getAttemptCount())
                        .payloadSnapshot(execution.getJob().getPayload())
                        .build());
            }
            jobExecutionRepository.save(execution);
        }
        return expired.size();
    }

    private void dispatchSingleDueJob(Job job, Instant now) {
        Instant scheduledSlot = job.getSchedule().getNextRunAt();
        if (scheduledSlot == null) {
            return;
        }

        String idempotencyKey = buildScheduledIdempotencyKey(job.getId(), scheduledSlot);
        if (jobExecutionRepository.existsByIdempotencyKey(idempotencyKey)) {
            log.debug("Skipping duplicate scheduled slot key={}", idempotencyKey);
        } else {
            executionStateMachine.validateTransition(ExecutionStatus.SCHEDULED, ExecutionStatus.QUEUED);
            JobExecution execution = JobExecution.builder()
                    .job(job)
                    .idempotencyKey(idempotencyKey)
                    .status(ExecutionStatus.QUEUED)
                    .priority(job.getPriority())
                    .attemptCount(0)
                    .maxRetries(job.getRetryPolicy().getMaxRetries())
                    .triggerType(TriggerType.SCHEDULED)
                    .scheduledAt(scheduledSlot)
                    .queuedAt(now)
                    .build();

            JobExecution savedExecution = jobExecutionRepository.save(execution);
            writeOutboxDispatchEvent(savedExecution, job, now);
        }

        advanceJobSchedule(job, scheduledSlot, now);
        jobRepository.save(job);
    }

    private void advanceJobSchedule(Job job, Instant scheduledSlot, Instant now) {
        if (job.getSchedule().getScheduleType() == ScheduleType.ONCE) {
            job.setStatus(JobStatus.COMPLETED);
            job.getSchedule().setNextRunAt(null);
            return;
        }

        Instant nextRun = scheduleCalculator.computeNextRunAfterDispatch(
                job.getSchedule(), scheduledSlot, now, properties.getMissedWindowPolicy());
        job.getSchedule().setNextRunAt(nextRun);
    }

    private void writeOutboxDispatchEvent(JobExecution execution, Job job, Instant now) {
        UUID eventId = UUID.randomUUID();
        ExecutionDispatchedEvent event = new ExecutionDispatchedEvent(
                eventId,
                execution.getId(),
                job.getId(),
                job.getJobType(),
                execution.getPriority(),
                execution.getAttemptCount(),
                job.getRetryPolicy().getTimeoutSeconds(),
                job.getPayload(),
                now);

        OutboxEvent outbox = OutboxEvent.builder()
                .id(eventId)
                .aggregateType("JobExecution")
                .aggregateId(execution.getId())
                .eventType("EXECUTION_DISPATCHED")
                .topic(KafkaTopics.topicForPriority(execution.getPriority()))
                .partitionKey(job.getId().toString())
                .payload(serializeEvent(event))
                .status(OutboxEventStatus.PENDING)
                .nextAttemptAt(now)
                .createdAt(now)
                .build();

        outboxEventRepository.save(outbox);
    }

    private String serializeEvent(ExecutionDispatchedEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize ExecutionDispatchedEvent", ex);
        }
    }

    public static String buildScheduledIdempotencyKey(UUID jobId, Instant scheduledSlot) {
        return "sched:" + jobId + ":" + scheduledSlot.getEpochSecond();
    }
}
