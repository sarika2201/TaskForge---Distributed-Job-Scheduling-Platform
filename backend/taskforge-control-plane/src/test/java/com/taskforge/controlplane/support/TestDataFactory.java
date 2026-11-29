package com.taskforge.controlplane.support;

import com.taskforge.common.model.BackoffStrategy;
import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.OutboxEventStatus;
import com.taskforge.common.model.ScheduleType;
import com.taskforge.common.model.TriggerType;
import com.taskforge.common.model.UserRole;
import com.taskforge.controlplane.entity.Job;
import com.taskforge.controlplane.entity.JobExecution;
import com.taskforge.controlplane.entity.OutboxEvent;
import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.entity.embedded.JobSchedule;
import com.taskforge.controlplane.entity.embedded.RetryPolicy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Static factory for building test entities with sensible defaults.
 *
 * WHY THIS EXISTS:
 * JPA entities have many non-null fields. Without a factory, every test method would have to
 * set all required fields manually — that's noisy, error-prone, and makes tests hard to read.
 * TestDataFactory provides fully-valid entities out of the box so test methods focus only on
 * the data that is relevant to what they are testing.
 *
 * HOW TO USE:
 *   User user = TestDataFactory.createUser();
 *   Job job = TestDataFactory.createJob(user);
 *   JobExecution exec = TestDataFactory.createJobExecution(job);
 *   // then override what you need:
 *   job.setStatus(JobStatus.PAUSED);
 */
public final class TestDataFactory {

    private TestDataFactory() { /* utility class */ }

    // -------------------------------------------------------------------------
    // User
    // -------------------------------------------------------------------------

    /**
     * Creates a valid OPERATOR user. Username is unique per call (UUID suffix).
     */
    public static User createUser() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return User.builder()
                .username("operator_" + suffix)
                .email("operator_" + suffix + "@taskforge.test")
                .passwordHash("$2a$10$dummyhashfortest")  // not real BCrypt; irrelevant to DB tests
                .role(UserRole.OPERATOR)
                .enabled(true)
                .build();
    }

    /**
     * Creates a valid ADMIN user. Username is unique per call.
     */
    public static User createAdminUser() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return User.builder()
                .username("admin_" + suffix)
                .email("admin_" + suffix + "@taskforge.test")
                .passwordHash("$2a$10$dummyhashfortest")
                .role(UserRole.ADMIN)
                .enabled(true)
                .build();
    }

    // -------------------------------------------------------------------------
    // Job
    // -------------------------------------------------------------------------

    /**
     * Creates a valid ACTIVE job owned by the given user.
     * The schedule's nextRunAt is set 10 minutes in the future by default.
     */
    public static Job createJob(User createdBy) {
        return Job.builder()
                .name("test-job-" + UUID.randomUUID().toString().substring(0, 8))
                .description("Auto-created test job")
                .jobType(JobType.HTTP_WEBHOOK)
                .payload("{\"url\":\"https://example.com/hook\"}")
                .priority(JobPriority.NORMAL)
                .status(JobStatus.ACTIVE)
                .schedule(JobSchedule.builder()
                        .scheduleType(ScheduleType.CRON)
                        .cronExpression("0 * * * *")
                        .timezone("UTC")
                        .nextRunAt(Instant.now().plus(10, ChronoUnit.MINUTES))
                        .build())
                .retryPolicy(RetryPolicy.builder()
                        .maxRetries(3)
                        .backoffStrategy(BackoffStrategy.EXPONENTIAL)
                        .initialRetryDelaySeconds(30)
                        .timeoutSeconds(300)
                        .build())
                .createdBy(createdBy)
                .build();
    }

    /**
     * Creates a job whose nextRunAt is in the past — useful for testing the due-jobs query.
     */
    public static Job createDueJob(User createdBy) {
        Job job = createJob(createdBy);
        job.setStatus(JobStatus.ACTIVE);
        job.getSchedule().setNextRunAt(Instant.now().minus(5, ChronoUnit.MINUTES));
        return job;
    }

    // -------------------------------------------------------------------------
    // JobExecution
    // -------------------------------------------------------------------------

    /**
     * Creates a valid SCHEDULED execution for the given job.
     * idempotencyKey is unique per call.
     */
    public static JobExecution createJobExecution(Job job) {
        return JobExecution.builder()
                .job(job)
                .idempotencyKey("exec-" + UUID.randomUUID())
                .status(ExecutionStatus.SCHEDULED)
                .priority(job.getPriority())
                .attemptCount(0)
                .maxRetries(job.getRetryPolicy().getMaxRetries())
                .triggerType(TriggerType.SCHEDULED)
                .scheduledAt(Instant.now())
                .fencingToken(0L)
                .build();
    }

    /**
     * Creates a RUNNING execution with an active lease that expires 30s from now.
     */
    public static JobExecution createRunningExecution(Job job) {
        JobExecution exec = createJobExecution(job);
        exec.setStatus(ExecutionStatus.RUNNING);
        exec.setWorkerId("worker-test-01");
        exec.setLeaseExpiresAt(Instant.now().plus(30, ChronoUnit.SECONDS));
        exec.setStartedAt(Instant.now());
        return exec;
    }

    /**
     * Creates a RUNNING execution whose lease already expired — simulates a crashed worker.
     */
    public static JobExecution createExpiredLeaseExecution(Job job) {
        JobExecution exec = createRunningExecution(job);
        exec.setLeaseExpiresAt(Instant.now().minus(60, ChronoUnit.SECONDS));
        return exec;
    }

    /**
     * Creates a RETRY_WAITING execution whose nextRetryAt is in the past — ready to be promoted.
     */
    public static JobExecution createRetryWaitingExecution(Job job) {
        JobExecution exec = createJobExecution(job);
        exec.setStatus(ExecutionStatus.RETRY_WAITING);
        exec.setAttemptCount(1);
        exec.setNextRetryAt(Instant.now().minus(10, ChronoUnit.SECONDS));
        return exec;
    }

    // -------------------------------------------------------------------------
    // OutboxEvent
    // -------------------------------------------------------------------------

    /**
     * Creates a PENDING outbox event for the given aggregate ID.
     * nextAttemptAt is set to now — immediately eligible for relay.
     */
    public static OutboxEvent createOutboxEvent(UUID aggregateId) {
        return OutboxEvent.builder()
                .aggregateType("JobExecution")
                .aggregateId(aggregateId)
                .eventType("EXECUTION_DISPATCHED")
                .topic("taskforge.jobs.normal")
                .partitionKey(aggregateId.toString())
                .payload("{\"executionId\":\"" + aggregateId + "\"}")
                .status(OutboxEventStatus.PENDING)
                .retryCount(0)
                .nextAttemptAt(Instant.now().minus(1, ChronoUnit.SECONDS))
                .createdAt(Instant.now())
                .build();
    }

    /**
     * Creates a PUBLISHED outbox event (already relayed to Kafka).
     */
    public static OutboxEvent createPublishedOutboxEvent(UUID aggregateId) {
        OutboxEvent event = createOutboxEvent(aggregateId);
        event.setStatus(OutboxEventStatus.PUBLISHED);
        event.setPublishedAt(Instant.now().minus(30, ChronoUnit.SECONDS));
        return event;
    }
}
