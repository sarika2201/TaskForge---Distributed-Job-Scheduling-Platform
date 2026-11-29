package com.taskforge.controlplane.service.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.taskforge.common.model.BackoffStrategy;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.ScheduleType;
import com.taskforge.common.model.UserRole;
import com.taskforge.controlplane.dto.common.PageResponse;
import com.taskforge.controlplane.dto.job.CreateJobRequest;
import com.taskforge.controlplane.dto.job.JobResponse;
import com.taskforge.controlplane.dto.job.UpdateJobRequest;
import com.taskforge.controlplane.entity.Job;
import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.entity.embedded.JobSchedule;
import com.taskforge.controlplane.entity.embedded.RetryPolicy;
import com.taskforge.controlplane.repository.JobExecutionRepository;
import com.taskforge.controlplane.repository.JobRepository;
import com.taskforge.controlplane.repository.UserRepository;
import com.taskforge.controlplane.security.AuthenticatedUser;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

@ExtendWith(MockitoExtension.class)
class JobServiceTest {

    @Mock private JobRepository jobRepository;
    @Mock private JobExecutionRepository jobExecutionRepository;
    @Mock private UserRepository userRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ScheduleCalculator scheduleCalculator = new ScheduleCalculator();
    private JobService jobService;

    private UUID ownerId;
    private UUID otherUserId;
    private User ownerEntity;
    private AuthenticatedUser ownerPrincipal;
    private AuthenticatedUser otherUserPrincipal;
    private AuthenticatedUser adminPrincipal;

    @BeforeEach
    void setUp() {
        jobService = new JobService(
                jobRepository, jobExecutionRepository, userRepository, scheduleCalculator, objectMapper);

        ownerId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();

        ownerEntity = User.builder()
                .id(ownerId)
                .username("alice")
                .email("alice@example.test")
                .passwordHash("hashed")
                .role(UserRole.USER)
                .enabled(true)
                .build();

        ownerPrincipal = new AuthenticatedUser(
                ownerId, UUID.randomUUID(), "alice", "alice@example.test", UserRole.USER, Instant.now());
        otherUserPrincipal = new AuthenticatedUser(
                otherUserId, UUID.randomUUID(), "bob", "bob@example.test", UserRole.USER, Instant.now());
        adminPrincipal = new AuthenticatedUser(
                UUID.randomUUID(), UUID.randomUUID(), "admin", "admin@example.test", UserRole.ADMIN, Instant.now());
    }

    @Test
    void createJobAppliesDefaultsAndPersistsEntity() {
        ObjectNode payload = objectMapper.createObjectNode().put("url", "https://example.test/hook");
        CreateJobRequest request = new CreateJobRequest(
                "daily-digest",
                "Send digest webhook",
                JobType.HTTP_WEBHOOK,
                payload,
                null,
                ScheduleType.INTERVAL,
                null,
                300,
                null,
                null,
                null,
                null,
                null,
                null,
                "digest-key-1");

        when(jobRepository.findByCreatedByIdAndIdempotencyKey(ownerId, "digest-key-1")).thenReturn(Optional.empty());
        when(userRepository.findById(ownerId)).thenReturn(Optional.of(ownerEntity));
        when(jobRepository.save(any(Job.class))).thenAnswer(inv -> {
            Job saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            saved.setCreatedAt(Instant.now());
            saved.setUpdatedAt(Instant.now());
            return saved;
        });

        JobResponse response = jobService.createJob(request, ownerPrincipal);

        assertThat(response.name()).isEqualTo("daily-digest");
        assertThat(response.priority()).isEqualTo(JobPriority.NORMAL);
        assertThat(response.status()).isEqualTo(JobStatus.ACTIVE);
        assertThat(response.maxRetries()).isEqualTo(3);
        assertThat(response.backoffStrategy()).isEqualTo(BackoffStrategy.EXPONENTIAL_JITTER);
        assertThat(response.timeoutSeconds()).isEqualTo(60);
        assertThat(response.createdBy().username()).isEqualTo("alice");
        assertThat(response.payload().get("url").asText()).isEqualTo("https://example.test/hook");
    }

    @Test
    void createJobReturnsExistingJobWhenIdempotencyKeyMatches() {
        Job existing = buildJob(UUID.randomUUID(), ownerEntity, JobStatus.ACTIVE);
        existing.setIdempotencyKey("dup-key");
        when(jobRepository.findByCreatedByIdAndIdempotencyKey(ownerId, "dup-key")).thenReturn(Optional.of(existing));

        CreateJobRequest request = new CreateJobRequest(
                "new-name", null, JobType.NOOP_TEST, null, null,
                ScheduleType.ONCE, null, null, null, null, null, null, null, null, "dup-key");

        JobResponse response = jobService.createJob(request, ownerPrincipal);

        assertThat(response.id()).isEqualTo(existing.getId());
        verify(jobRepository, never()).save(any());
    }

    @Test
    void createJobRejectsNonObjectPayload() {
        ArrayNode arrayPayload = objectMapper.createArrayNode().add("bad");
        CreateJobRequest request = new CreateJobRequest(
                "bad-payload", null, JobType.NOOP_TEST, arrayPayload, null,
                ScheduleType.ONCE, null, null, null, null, null, null, null, null, null);

        when(userRepository.findById(ownerId)).thenReturn(Optional.of(ownerEntity));

        assertThatThrownBy(() -> jobService.createJob(request, ownerPrincipal))
                .isInstanceOf(JobException.class)
                .hasMessageContaining("JSON object");
    }

    @Test
    @SuppressWarnings("unchecked")
    void listJobsCapsPageSizeMapsNextRunAtAndRejectsUnknownSort() {
        Job job = buildJob(UUID.randomUUID(), ownerEntity, JobStatus.ACTIVE);
        when(jobRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(job)));

        Pageable requested = PageRequest.of(0, 500, Sort.by(Sort.Direction.ASC, "nextRunAt"));
        PageResponse<JobResponse> page = jobService.listJobs(
                JobStatus.ACTIVE, JobPriority.HIGH, JobType.HTTP_WEBHOOK, "digest", requested, ownerPrincipal);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(jobRepository).findAll(any(Specification.class), pageableCaptor.capture());

        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(100);
        assertThat(pageableCaptor.getValue().getSort().getOrderFor("schedule.nextRunAt")).isNotNull();
        assertThat(page.content()).hasSize(1);

        Pageable badSort = PageRequest.of(0, 10, Sort.by("passwordHash"));
        assertThatThrownBy(() -> jobService.listJobs(null, null, null, null, badSort, adminPrincipal))
                .isInstanceOf(JobException.class)
                .hasMessageContaining("Unsupported sort field");
    }

    @Test
    void ownershipIsEnforcedForNonAdminUsers() {
        UUID jobId = UUID.randomUUID();
        Job job = buildJob(jobId, ownerEntity, JobStatus.ACTIVE);
        when(jobRepository.findWithCreatorById(jobId)).thenReturn(Optional.of(job));

        assertThat(jobService.getJob(jobId, ownerPrincipal).id()).isEqualTo(jobId);
        assertThat(jobService.getJob(jobId, adminPrincipal).id()).isEqualTo(jobId);

        assertThatThrownBy(() -> jobService.getJob(jobId, otherUserPrincipal))
                .isInstanceOf(JobException.class)
                .extracting(ex -> ((JobException) ex).getStatus())
                .isEqualTo(403);
    }

    @Test
    void updateJobModifiesMutableFieldsAndRejectsTerminalJobs() {
        UUID jobId = UUID.randomUUID();
        Job activeJob = buildJob(jobId, ownerEntity, JobStatus.ACTIVE);
        when(jobRepository.findWithCreatorById(jobId)).thenReturn(Optional.of(activeJob));
        when(jobRepository.save(any(Job.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateJobRequest update = new UpdateJobRequest(
                "updated-name", "Updated description", null, JobPriority.HIGH,
                ScheduleType.INTERVAL, null, 600, "UTC", null,
                5, BackoffStrategy.FIXED, 20, 120);

        JobResponse updated = jobService.updateJob(jobId, update, ownerPrincipal);
        assertThat(updated.name()).isEqualTo("updated-name");
        assertThat(updated.priority()).isEqualTo(JobPriority.HIGH);
        assertThat(updated.scheduleType()).isEqualTo(ScheduleType.INTERVAL);
        assertThat(updated.intervalSeconds()).isEqualTo(600);
        assertThat(updated.maxRetries()).isEqualTo(5);
        assertThat(updated.timeoutSeconds()).isEqualTo(120);

        activeJob.setStatus(JobStatus.CANCELLED);
        assertThatThrownBy(() -> jobService.updateJob(jobId, update, ownerPrincipal))
                .isInstanceOf(JobException.class)
                .extracting(ex -> ((JobException) ex).getStatus())
                .isEqualTo(409);
    }

    @Test
    void updateJobHonorsExplicitNextRunAtForCronSchedule() {
        UUID jobId = UUID.randomUUID();
        Job job = buildJob(jobId, ownerEntity, JobStatus.ACTIVE);
        job.getSchedule().setScheduleType(ScheduleType.CRON);
        job.getSchedule().setCronExpression("0 0 * * * *");
        Instant requestedNextRun = Instant.parse("2030-01-01T12:00:00Z");
        when(jobRepository.findWithCreatorById(jobId)).thenReturn(Optional.of(job));
        when(jobRepository.save(any(Job.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateJobRequest update = new UpdateJobRequest(
                null, null, null, null, null, null, null, null, requestedNextRun,
                null, null, null, null);

        assertThat(jobService.updateJob(jobId, update, ownerPrincipal).nextRunAt())
                .isEqualTo(requestedNextRun);
    }

    @Test
    void pauseResumeAndCancelValidateStateTransitions() {
        UUID jobId = UUID.randomUUID();
        Job job = buildJob(jobId, ownerEntity, JobStatus.ACTIVE);
        when(jobRepository.findWithCreatorById(jobId)).thenReturn(Optional.of(job));
        when(jobRepository.save(any(Job.class))).thenAnswer(inv -> inv.getArgument(0));

        JobResponse paused = jobService.pauseJob(jobId, ownerPrincipal);
        assertThat(paused.status()).isEqualTo(JobStatus.PAUSED);

        assertThatThrownBy(() -> jobService.pauseJob(jobId, ownerPrincipal))
                .isInstanceOf(JobException.class)
                .extracting(ex -> ((JobException) ex).getStatus())
                .isEqualTo(409);

        JobResponse resumed = jobService.resumeJob(jobId, ownerPrincipal);
        assertThat(resumed.status()).isEqualTo(JobStatus.ACTIVE);
        assertThat(resumed.nextRunAt()).isNotNull();

        JobResponse cancelled = jobService.cancelJob(jobId, ownerPrincipal);
        assertThat(cancelled.status()).isEqualTo(JobStatus.CANCELLED);
        assertThat(cancelled.nextRunAt()).isNull();

        assertThatThrownBy(() -> jobService.resumeJob(jobId, ownerPrincipal))
                .isInstanceOf(JobException.class)
                .extracting(ex -> ((JobException) ex).getStatus())
                .isEqualTo(409);
    }

    @Test
    void deleteJobEnforcesEligibilityAndPreservesHistoryWhenExecutionsExist() {
        UUID jobId = UUID.randomUUID();
        Job job = buildJob(jobId, ownerEntity, JobStatus.ACTIVE);
        when(jobRepository.findWithCreatorById(jobId)).thenReturn(Optional.of(job));

        // Active job cannot be deleted
        assertThatThrownBy(() -> jobService.deleteJob(jobId, ownerPrincipal))
                .isInstanceOf(JobException.class)
                .extracting(ex -> ((JobException) ex).getStatus())
                .isEqualTo(409);

        // Job with active executions cannot be deleted
        job.setStatus(JobStatus.PAUSED);
        when(jobExecutionRepository.existsByJobIdAndStatusIn(eq(jobId), any())).thenReturn(true);
        assertThatThrownBy(() -> jobService.deleteJob(jobId, ownerPrincipal))
                .isInstanceOf(JobException.class)
                .extracting(ex -> ((JobException) ex).getStatus())
                .isEqualTo(409);

        // Job with historical executions is archived instead of hard-deleted
        when(jobExecutionRepository.existsByJobIdAndStatusIn(eq(jobId), any())).thenReturn(false);
        when(jobExecutionRepository.existsByJobId(jobId)).thenReturn(true);
        jobService.deleteJob(jobId, ownerPrincipal);
        assertThat(job.getStatus()).isEqualTo(JobStatus.ARCHIVED);
        verify(jobRepository).save(job);
        verify(jobRepository, never()).delete(job);

        // Job with no executions is hard-deleted
        job.setStatus(JobStatus.CANCELLED);
        when(jobExecutionRepository.existsByJobId(jobId)).thenReturn(false);
        jobService.deleteJob(jobId, ownerPrincipal);
        verify(jobRepository).delete(job);
    }

    private Job buildJob(UUID jobId, User creator, JobStatus status) {
        return Job.builder()
                .id(jobId)
                .name("sample-job")
                .description("Sample description")
                .jobType(JobType.HTTP_WEBHOOK)
                .payload("{\"url\":\"https://example.test\"}")
                .priority(JobPriority.NORMAL)
                .status(status)
                .schedule(JobSchedule.builder()
                        .scheduleType(ScheduleType.INTERVAL)
                        .intervalSeconds(60)
                        .timezone("UTC")
                        .nextRunAt(Instant.now().plusSeconds(60))
                        .build())
                .retryPolicy(RetryPolicy.builder()
                        .maxRetries(3)
                        .backoffStrategy(BackoffStrategy.EXPONENTIAL_JITTER)
                        .initialRetryDelaySeconds(10)
                        .timeoutSeconds(60)
                        .build())
                .createdBy(creator)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }
}
