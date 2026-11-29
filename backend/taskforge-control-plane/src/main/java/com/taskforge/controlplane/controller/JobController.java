package com.taskforge.controlplane.controller;

import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.controlplane.dto.common.PageResponse;
import com.taskforge.controlplane.dto.job.CreateJobRequest;
import com.taskforge.controlplane.dto.job.JobResponse;
import com.taskforge.controlplane.dto.job.UpdateJobRequest;
import com.taskforge.controlplane.exception.AuthExceptionHandler.ApiError;
import com.taskforge.controlplane.security.AuthenticatedUser;
import com.taskforge.controlplane.service.job.JobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/jobs")
@RequiredArgsConstructor
@Tag(name = "Jobs", description = "Endpoints for creating, querying, updating, and managing job lifecycles")
public class JobController {

    private final JobService jobService;

    @PostMapping
    @Operation(summary = "Create a new job", description = "Creates a new scheduled or one-off job owned by the authenticated user.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Job created"),
            @ApiResponse(responseCode = "400", description = "Invalid job configuration",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public ResponseEntity<JobResponse> createJob(
            @Valid @RequestBody CreateJobRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(jobService.createJob(request, user));
    }

    @GetMapping
    @Operation(summary = "List jobs", description = "Lists jobs with optional filtering by status, priority, jobType, text search, sorting, and pagination. USER accounts see only their own jobs; ADMIN accounts see all jobs.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Jobs retrieved"),
            @ApiResponse(responseCode = "400", description = "Invalid filter or sort parameter",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public PageResponse<JobResponse> listJobs(
            @Parameter(description = "Filter by job lifecycle status")
            @RequestParam(required = false) JobStatus status,
            @Parameter(description = "Filter by execution priority")
            @RequestParam(required = false) JobPriority priority,
            @Parameter(description = "Filter by allow-listed job type")
            @RequestParam(required = false) JobType jobType,
            @Parameter(description = "Case-insensitive search across job name and description")
            @RequestParam(required = false) String search,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return jobService.listJobs(status, priority, jobType, search, pageable, user);
    }

    @GetMapping("/{jobId}")
    @Operation(summary = "Get job details", description = "Retrieves a single job by ID. Enforces ownership for non-admin users.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Job found"),
            @ApiResponse(responseCode = "403", description = "Forbidden",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Job not found",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public JobResponse getJob(
            @PathVariable UUID jobId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return jobService.getJob(jobId, user);
    }

    @PatchMapping("/{jobId}")
    @Operation(summary = "Update job configuration", description = "Partially updates mutable configuration of an ACTIVE or PAUSED job.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Job updated"),
            @ApiResponse(responseCode = "400", description = "Invalid update request",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "403", description = "Forbidden",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Job not found",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Job is in a terminal state",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public JobResponse updateJob(
            @PathVariable UUID jobId,
            @Valid @RequestBody UpdateJobRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return jobService.updateJob(jobId, request, user);
    }

    @PostMapping("/{jobId}/pause")
    @Operation(summary = "Pause an active job", description = "Transitions an ACTIVE job to PAUSED.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Job paused"),
            @ApiResponse(responseCode = "403", description = "Forbidden",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Job not found",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Job is not ACTIVE",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public JobResponse pauseJob(
            @PathVariable UUID jobId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return jobService.pauseJob(jobId, user);
    }

    @PostMapping("/{jobId}/resume")
    @Operation(summary = "Resume a paused job", description = "Transitions a PAUSED job back to ACTIVE and recomputes nextRunAt.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Job resumed"),
            @ApiResponse(responseCode = "403", description = "Forbidden",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Job not found",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Job is not PAUSED",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public JobResponse resumeJob(
            @PathVariable UUID jobId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return jobService.resumeJob(jobId, user);
    }

    @PostMapping("/{jobId}/cancel")
    @Operation(summary = "Cancel a job", description = "Transitions an ACTIVE or PAUSED job to CANCELLED and clears its nextRunAt.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Job cancelled"),
            @ApiResponse(responseCode = "403", description = "Forbidden",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Job not found",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Job cannot be cancelled from current status",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public JobResponse cancelJob(
            @PathVariable UUID jobId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return jobService.cancelJob(jobId, user);
    }

    @DeleteMapping("/{jobId}")
    @Operation(summary = "Delete an eligible job", description = "Deletes a PAUSED, COMPLETED, or CANCELLED job with no active executions. Jobs with historical executions are archived to preserve execution audit history.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Job deleted or archived"),
            @ApiResponse(responseCode = "403", description = "Forbidden",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Job not found",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Job is ACTIVE, already archived, or has active executions",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public ResponseEntity<Void> deleteJob(
            @PathVariable UUID jobId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        jobService.deleteJob(jobId, user);
        return ResponseEntity.noContent().build();
    }
}
