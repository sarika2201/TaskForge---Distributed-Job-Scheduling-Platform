package com.taskforge.controlplane.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.BackoffStrategy;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.ScheduleType;
import com.taskforge.common.model.UserRole;
import com.taskforge.controlplane.config.SecurityConfig;
import com.taskforge.controlplane.dto.common.PageResponse;
import com.taskforge.controlplane.dto.job.JobOwnerResponse;
import com.taskforge.controlplane.dto.job.JobResponse;
import com.taskforge.controlplane.exception.AuthExceptionHandler;
import com.taskforge.controlplane.exception.GlobalExceptionHandler;
import com.taskforge.controlplane.security.AuthenticatedUser;
import com.taskforge.controlplane.security.SecurityErrorHandlers;
import com.taskforge.controlplane.security.jwt.JwtAuthenticationFilter;
import com.taskforge.controlplane.service.job.JobException;
import com.taskforge.controlplane.service.job.JobService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(JobController.class)
@Import({SecurityConfig.class, SecurityErrorHandlers.class, AuthExceptionHandler.class, GlobalExceptionHandler.class})
class JobControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockitoBean private JobService jobService;
    @MockitoBean private JwtAuthenticationFilter jwtAuthenticationFilter;

    private final UUID userId = UUID.randomUUID();
    private final UUID jobId = UUID.randomUUID();
    private UsernamePasswordAuthenticationToken userAuth;
    private JobResponse sampleResponse;

    @BeforeEach
    void setUp() throws Exception {
        doAnswer(invocation -> {
            ((FilterChain) invocation.getArgument(2)).doFilter(
                    (ServletRequest) invocation.getArgument(0), (ServletResponse) invocation.getArgument(1));
            return null;
        }).when(jwtAuthenticationFilter).doFilter(any(), any(), any());

        AuthenticatedUser principal = new AuthenticatedUser(
                userId, UUID.randomUUID(), "alice", "alice@example.test", UserRole.USER, Instant.now());
        userAuth = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        sampleResponse = new JobResponse(
                jobId,
                "daily-digest",
                "Send daily digest",
                JobType.HTTP_WEBHOOK,
                objectMapper.createObjectNode().put("url", "https://example.test/hook"),
                JobPriority.HIGH,
                ScheduleType.CRON,
                "0 0 8 * * *",
                null,
                "UTC",
                Instant.parse("2026-11-30T08:00:00Z"),
                JobStatus.ACTIVE,
                3,
                BackoffStrategy.EXPONENTIAL_JITTER,
                10,
                30,
                "digest-v1",
                new JobOwnerResponse(userId, "alice"),
                Instant.parse("2026-11-29T10:00:00Z"),
                Instant.parse("2026-11-29T10:00:00Z"));
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
    }

    @Test
    void createJobReturns201AndValidatesInput() throws Exception {
        when(jobService.createJob(any(), any())).thenReturn(sampleResponse);

        String validBody = objectMapper.writeValueAsString(Map.of(
                "name", "daily-digest",
                "jobType", "HTTP_WEBHOOK",
                "scheduleType", "CRON",
                "cronExpression", "0 0 8 * * *",
                "priority", "HIGH"));

        mockMvc.perform(post("/api/v1/jobs")
                        .with(authentication(userAuth))
                        .contentType("application/json")
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(jobId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.createdBy.username").value("alice"));

        String invalidBody = objectMapper.writeValueAsString(Map.of(
                "name", "x",
                "maxRetries", -1));

        mockMvc.perform(post("/api/v1/jobs")
                        .with(authentication(userAuth))
                        .contentType("application/json")
                        .content(invalidBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.jobType").exists());

        verify(jobService, never()).createJob(argThatIsInvalid(), any());
    }

    private static com.taskforge.controlplane.dto.job.CreateJobRequest argThatIsInvalid() {
        return org.mockito.ArgumentMatchers.argThat(req -> req != null && "x".equals(req.name()));
    }

    @Test
    void listJobsSupportsFiltersSearchAndPagination() throws Exception {
        PageResponse<JobResponse> page = new PageResponse<>(List.of(sampleResponse), 0, 20, 1, 1, true);
        when(jobService.listJobs(eq(JobStatus.ACTIVE), eq(JobPriority.HIGH), eq(JobType.HTTP_WEBHOOK),
                eq("digest"), any(), any())).thenReturn(page);

        mockMvc.perform(get("/api/v1/jobs")
                        .with(authentication(userAuth))
                        .param("status", "ACTIVE")
                        .param("priority", "HIGH")
                        .param("jobType", "HTTP_WEBHOOK")
                        .param("search", "digest")
                        .param("page", "0")
                        .param("size", "20")
                        .param("sort", "createdAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("daily-digest"))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/v1/jobs")
                        .with(authentication(userAuth))
                        .param("status", "INVALID_ENUM"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_PARAMETER"));
    }

    @Test
    void getJobHandlesSuccessForbiddenNotFoundAndInvalidUuid() throws Exception {
        when(jobService.getJob(eq(jobId), any())).thenReturn(sampleResponse);

        mockMvc.perform(get("/api/v1/jobs/" + jobId).with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(jobId.toString()));

        UUID forbiddenId = UUID.randomUUID();
        when(jobService.getJob(eq(forbiddenId), any()))
                .thenThrow(JobException.forbidden("You do not have permission to access this job"));

        mockMvc.perform(get("/api/v1/jobs/" + forbiddenId).with(authentication(userAuth)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));

        UUID missingId = UUID.randomUUID();
        when(jobService.getJob(eq(missingId), any()))
                .thenThrow(JobException.notFound("Job not found"));

        mockMvc.perform(get("/api/v1/jobs/" + missingId).with(authentication(userAuth)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("JOB_NOT_FOUND"));

        mockMvc.perform(get("/api/v1/jobs/not-a-uuid").with(authentication(userAuth)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_PARAMETER"));
    }

    @Test
    void updatePauseResumeCancelAndDeleteEndpointsWork() throws Exception {
        when(jobService.updateJob(eq(jobId), any(), any())).thenReturn(sampleResponse);
        when(jobService.pauseJob(eq(jobId), any())).thenReturn(sampleResponse);
        when(jobService.resumeJob(eq(jobId), any())).thenReturn(sampleResponse);
        when(jobService.cancelJob(eq(jobId), any())).thenReturn(sampleResponse);
        doNothing().when(jobService).deleteJob(eq(jobId), any());

        mockMvc.perform(patch("/api/v1/jobs/" + jobId)
                        .with(authentication(userAuth))
                        .contentType("application/json")
                        .content("{\"priority\":\"HIGH\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/pause").with(authentication(userAuth)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/resume").with(authentication(userAuth)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/jobs/" + jobId + "/cancel").with(authentication(userAuth)))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/jobs/" + jobId).with(authentication(userAuth)))
                .andExpect(status().isNoContent());

        UUID ineligibleId = UUID.randomUUID();
        doThrow(JobException.conflict("JOB_NOT_DELETABLE", "Cannot delete an ACTIVE job"))
                .when(jobService).deleteJob(eq(ineligibleId), any());

        mockMvc.perform(delete("/api/v1/jobs/" + ineligibleId).with(authentication(userAuth)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("JOB_NOT_DELETABLE"));
    }
}
