package com.taskforge.controlplane.service.job;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.BackoffStrategy;
import com.taskforge.common.model.ExecutionStatus;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.ScheduleType;
import com.taskforge.common.model.UserRole;
import com.taskforge.controlplane.dto.common.PageResponse;
import com.taskforge.controlplane.dto.job.CreateJobRequest;
import com.taskforge.controlplane.dto.job.JobOwnerResponse;
import com.taskforge.controlplane.dto.job.JobResponse;
import com.taskforge.controlplane.dto.job.UpdateJobRequest;
import com.taskforge.controlplane.entity.Job;
import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.entity.embedded.JobSchedule;
import com.taskforge.controlplane.entity.embedded.RetryPolicy;
import com.taskforge.controlplane.repository.JobExecutionRepository;
import com.taskforge.controlplane.repository.JobRepository;
import com.taskforge.controlplane.repository.UserRepository;
import com.taskforge.controlplane.repository.specification.JobSpecifications;
import com.taskforge.controlplane.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business logic for job lifecycle management: creation, discovery, configuration updates,
 * pause/resume/cancel state transitions, and deletion eligibility checks.
 */
@Service
@RequiredArgsConstructor
public class JobService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int DEFAULT_MAX_RETRIES = 3;
    private static final int DEFAULT_INITIAL_RETRY_DELAY_SECONDS = 10;
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    private static final Set<ExecutionStatus> ACTIVE_EXECUTION_STATUSES = EnumSet.of(
            ExecutionStatus.SCHEDULED,
            ExecutionStatus.QUEUED,
            ExecutionStatus.RUNNING,
            ExecutionStatus.RETRY_WAITING);

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "createdAt", "createdAt",
            "updatedAt", "updatedAt",
            "name", "name",
            "priority", "priority",
            "status", "status",
            "jobType", "jobType",
            "nextRunAt", "schedule.nextRunAt");

    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final UserRepository userRepository;
    private final ScheduleCalculator scheduleCalculator;
    private final ObjectMapper objectMapper;
    private final Clock clock = Clock.systemUTC();

    @Transactional
    public JobResponse createJob(CreateJobRequest request, AuthenticatedUser actor) {
        String normalizedKey = normalizeOptionalText(request.idempotencyKey());
        if (normalizedKey != null) {
            var existing = jobRepository.findByCreatedByIdAndIdempotencyKey(actor.id(), normalizedKey);
            if (existing.isPresent()) {
                return toResponse(existing.get());
            }
        }

        User owner = userRepository.findById(actor.id())
                .orElseThrow(() -> JobException.notFound("Authenticated user account not found"));

        Instant now = Instant.now(clock);
        JobSchedule schedule = scheduleCalculator.buildAndValidate(
                request.scheduleType(),
                request.cronExpression(),
                request.intervalSeconds(),
                request.timezone(),
                request.nextRunAt(),
                now);

        RetryPolicy retryPolicy = RetryPolicy.builder()
                .maxRetries(request.maxRetries() != null ? request.maxRetries() : DEFAULT_MAX_RETRIES)
                .backoffStrategy(request.backoffStrategy() != null
                        ? request.backoffStrategy()
                        : BackoffStrategy.EXPONENTIAL_JITTER)
                .initialRetryDelaySeconds(request.initialRetryDelaySeconds() != null
                        ? request.initialRetryDelaySeconds()
                        : DEFAULT_INITIAL_RETRY_DELAY_SECONDS)
                .timeoutSeconds(request.timeoutSeconds() != null
                        ? request.timeoutSeconds()
                        : DEFAULT_TIMEOUT_SECONDS)
                .build();

        Job job = Job.builder()
                .name(request.name().trim())
                .description(normalizeOptionalText(request.description()))
                .jobType(request.jobType())
                .payload(serializePayload(request.payload()))
                .priority(request.priority() != null ? request.priority() : JobPriority.NORMAL)
                .schedule(schedule)
                .status(JobStatus.ACTIVE)
                .retryPolicy(retryPolicy)
                .idempotencyKey(normalizedKey)
                .createdBy(owner)
                .build();

        return toResponse(jobRepository.save(job));
    }

    @Transactional(readOnly = true)
    public PageResponse<JobResponse> listJobs(
            JobStatus status,
            JobPriority priority,
            JobType jobType,
            String search,
            Pageable pageable,
            AuthenticatedUser actor) {
        UUID ownerFilter = actor.role() == UserRole.ADMIN ? null : actor.id();
        Pageable sanitized = sanitizePageable(pageable);
        Page<Job> page = jobRepository.findAll(
                JobSpecifications.withFilters(ownerFilter, status, priority, jobType, search),
                sanitized);
        return PageResponse.from(page.map(this::toResponse));
    }

    @Transactional(readOnly = true)
    public JobResponse getJob(UUID jobId, AuthenticatedUser actor) {
        Job job = loadAndAuthorize(jobId, actor);
        return toResponse(job);
    }

    @Transactional
    public JobResponse updateJob(UUID jobId, UpdateJobRequest request, AuthenticatedUser actor) {
        Job job = loadAndAuthorize(jobId, actor);

        if (job.getStatus() == JobStatus.COMPLETED
                || job.getStatus() == JobStatus.CANCELLED
                || job.getStatus() == JobStatus.ARCHIVED) {
            throw JobException.conflict("JOB_NOT_MODIFIABLE",
                    "Cannot update a job in " + job.getStatus() + " status");
        }

        if (request.name() != null) {
            String trimmedName = request.name().trim();
            if (trimmedName.length() < 2) {
                throw JobException.badRequest("INVALID_JOB_NAME", "Job name must be at least 2 characters");
            }
            job.setName(trimmedName);
        }
        if (request.description() != null) {
            job.setDescription(normalizeOptionalText(request.description()));
        }
        if (request.payload() != null) {
            job.setPayload(serializePayload(request.payload()));
        }
        if (request.priority() != null) {
            job.setPriority(request.priority());
        }

        applyRetryPolicyUpdates(job, request);
        applyScheduleUpdates(job, request);

        return toResponse(jobRepository.save(job));
    }

    @Transactional
    public JobResponse pauseJob(UUID jobId, AuthenticatedUser actor) {
        Job job = loadAndAuthorize(jobId, actor);
        if (job.getStatus() != JobStatus.ACTIVE) {
            throw JobException.conflict("INVALID_JOB_TRANSITION",
                    "Only ACTIVE jobs can be paused (current status: " + job.getStatus() + ")");
        }
        job.setStatus(JobStatus.PAUSED);
        return toResponse(jobRepository.save(job));
    }

    @Transactional
    public JobResponse resumeJob(UUID jobId, AuthenticatedUser actor) {
        Job job = loadAndAuthorize(jobId, actor);
        if (job.getStatus() != JobStatus.PAUSED) {
            throw JobException.conflict("INVALID_JOB_TRANSITION",
                    "Only PAUSED jobs can be resumed (current status: " + job.getStatus() + ")");
        }
        Instant nextRun = scheduleCalculator.computeNextRunForResume(job.getSchedule(), Instant.now(clock));
        job.getSchedule().setNextRunAt(nextRun);
        job.setStatus(JobStatus.ACTIVE);
        return toResponse(jobRepository.save(job));
    }

    @Transactional
    public JobResponse cancelJob(UUID jobId, AuthenticatedUser actor) {
        Job job = loadAndAuthorize(jobId, actor);
        if (job.getStatus() != JobStatus.ACTIVE && job.getStatus() != JobStatus.PAUSED) {
            throw JobException.conflict("INVALID_JOB_TRANSITION",
                    "Only ACTIVE or PAUSED jobs can be cancelled (current status: " + job.getStatus() + ")");
        }
        job.setStatus(JobStatus.CANCELLED);
        job.getSchedule().setNextRunAt(null);
        return toResponse(jobRepository.save(job));
    }

    @Transactional
    public void deleteJob(UUID jobId, AuthenticatedUser actor) {
        Job job = loadAndAuthorize(jobId, actor);

        if (job.getStatus() == JobStatus.ACTIVE) {
            throw JobException.conflict("JOB_NOT_DELETABLE",
                    "Cannot delete an ACTIVE job; pause or cancel it first");
        }
        if (job.getStatus() == JobStatus.ARCHIVED) {
            throw JobException.conflict("JOB_ALREADY_ARCHIVED",
                    "Job has already been archived");
        }
        if (jobExecutionRepository.existsByJobIdAndStatusIn(jobId, ACTIVE_EXECUTION_STATUSES)) {
            throw JobException.conflict("JOB_HAS_ACTIVE_EXECUTIONS",
                    "Cannot delete job while executions are scheduled, queued, running, or waiting for retry");
        }

        if (jobExecutionRepository.existsByJobId(jobId)) {
            job.setStatus(JobStatus.ARCHIVED);
            job.getSchedule().setNextRunAt(null);
            jobRepository.save(job);
        } else {
            jobRepository.delete(job);
        }
    }

    private Job loadAndAuthorize(UUID jobId, AuthenticatedUser actor) {
        Job job = jobRepository.findWithCreatorById(jobId)
                .orElseThrow(() -> JobException.notFound("Job not found: " + jobId));
        if (actor.role() != UserRole.ADMIN && !job.getCreatedBy().getId().equals(actor.id())) {
            throw JobException.forbidden("You do not have permission to access this job");
        }
        return job;
    }

    private void applyRetryPolicyUpdates(Job job, UpdateJobRequest request) {
        RetryPolicy policy = job.getRetryPolicy();
        if (request.maxRetries() != null) {
            policy.setMaxRetries(request.maxRetries());
        }
        if (request.backoffStrategy() != null) {
            policy.setBackoffStrategy(request.backoffStrategy());
        }
        if (request.initialRetryDelaySeconds() != null) {
            policy.setInitialRetryDelaySeconds(request.initialRetryDelaySeconds());
        }
        if (request.timeoutSeconds() != null) {
            policy.setTimeoutSeconds(request.timeoutSeconds());
        }
    }

    private void applyScheduleUpdates(Job job, UpdateJobRequest request) {
        boolean scheduleChanged = request.scheduleType() != null
                || request.cronExpression() != null
                || request.intervalSeconds() != null
                || request.timezone() != null
                || request.nextRunAt() != null;
        if (!scheduleChanged) {
            return;
        }

        JobSchedule existing = job.getSchedule();
        ScheduleType targetType = request.scheduleType() != null
                ? request.scheduleType()
                : existing.getScheduleType();
        String targetCron = request.cronExpression() != null
                ? request.cronExpression()
                : existing.getCronExpression();
        Integer targetInterval = request.intervalSeconds() != null
                ? request.intervalSeconds()
                : existing.getIntervalSeconds();
        String targetTimezone = request.timezone() != null
                ? request.timezone()
                : existing.getTimezone();
        Instant targetNextRunAt = request.nextRunAt() != null
                ? request.nextRunAt()
                : existing.getNextRunAt();

        JobSchedule updated = scheduleCalculator.buildAndValidate(
                targetType,
                targetCron,
                targetInterval,
                targetTimezone,
                targetNextRunAt,
                Instant.now(clock));

        // An explicit nextRunAt is useful when rescheduling an existing cron or interval job.
        // The calculator derives a default next time for those schedule types, so apply the
        // requested override after validating the rest of the schedule.
        if (request.nextRunAt() != null) {
            updated.setNextRunAt(request.nextRunAt());
        }

        if (job.getStatus() == JobStatus.PAUSED) {
            updated.setNextRunAt(null);
        }
        job.setSchedule(updated);
    }

    private Pageable sanitizePageable(Pageable pageable) {
        int pageNumber = Math.max(pageable.getPageNumber(), 0);
        int pageSize = pageable.getPageSize() < 1
                ? 20
                : Math.min(pageable.getPageSize(), MAX_PAGE_SIZE);

        Sort sort = pageable.getSort();
        if (sort.isUnsorted()) {
            return PageRequest.of(pageNumber, pageSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        }

        List<Sort.Order> mappedOrders = sort.stream()
                .map(order -> {
                    String mappedProperty = ALLOWED_SORT_FIELDS.get(order.getProperty());
                    if (mappedProperty == null) {
                        throw JobException.badRequest("INVALID_SORT_FIELD",
                                "Unsupported sort field '" + order.getProperty() + "'");
                    }
                    return new Sort.Order(order.getDirection(), mappedProperty);
                })
                .toList();

        return PageRequest.of(pageNumber, pageSize, Sort.by(mappedOrders));
    }

    private String serializePayload(JsonNode payload) {
        if (payload == null || payload.isNull()) {
            return "{}";
        }
        if (!payload.isObject()) {
            throw JobException.badRequest("INVALID_PAYLOAD", "Job payload must be a JSON object");
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw JobException.badRequest("INVALID_PAYLOAD", "Unable to serialize job payload");
        }
    }

    private JsonNode deserializePayload(String payloadJson) {
        try {
            return objectMapper.readTree(payloadJson == null || payloadJson.isBlank() ? "{}" : payloadJson);
        } catch (JsonProcessingException ex) {
            return objectMapper.createObjectNode();
        }
    }

    private String normalizeOptionalText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private JobResponse toResponse(Job job) {
        JobSchedule schedule = job.getSchedule();
        RetryPolicy retry = job.getRetryPolicy();
        User creator = job.getCreatedBy();

        return new JobResponse(
                job.getId(),
                job.getName(),
                job.getDescription(),
                job.getJobType(),
                deserializePayload(job.getPayload()),
                job.getPriority(),
                schedule.getScheduleType(),
                schedule.getCronExpression(),
                schedule.getIntervalSeconds(),
                schedule.getTimezone(),
                schedule.getNextRunAt(),
                job.getStatus(),
                retry.getMaxRetries(),
                retry.getBackoffStrategy(),
                retry.getInitialRetryDelaySeconds(),
                retry.getTimeoutSeconds(),
                job.getIdempotencyKey(),
                new JobOwnerResponse(creator.getId(), creator.getUsername()),
                job.getCreatedAt(),
                job.getUpdatedAt());
    }
}
