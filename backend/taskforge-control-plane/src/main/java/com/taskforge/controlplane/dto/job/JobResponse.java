package com.taskforge.controlplane.dto.job;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskforge.common.model.BackoffStrategy;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.ScheduleType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Public API representation of a Job definition.
 */
@Schema(description = "Job definition details")
public record JobResponse(
        @Schema(description = "Unique job identifier")
        UUID id,
        @Schema(description = "Job name", example = "send-daily-digest-webhook")
        String name,
        @Schema(description = "Optional job description")
        String description,
        @Schema(description = "Allow-listed handler type")
        JobType jobType,
        @Schema(description = "Handler-specific JSON payload")
        JsonNode payload,
        @Schema(description = "Execution priority")
        JobPriority priority,
        @Schema(description = "Schedule mode")
        ScheduleType scheduleType,
        @Schema(description = "Cron expression when scheduleType is CRON", example = "0 0 8 * * *")
        String cronExpression,
        @Schema(description = "Interval in seconds when scheduleType is INTERVAL", example = "300")
        Integer intervalSeconds,
        @Schema(description = "IANA timezone used to evaluate CRON schedules", example = "UTC")
        String timezone,
        @Schema(description = "Next scheduled execution timestamp (UTC)")
        Instant nextRunAt,
        @Schema(description = "Current job lifecycle status")
        JobStatus status,
        @Schema(description = "Maximum retry attempts on failure", example = "3")
        int maxRetries,
        @Schema(description = "Retry backoff strategy")
        BackoffStrategy backoffStrategy,
        @Schema(description = "Initial retry delay in seconds", example = "10")
        int initialRetryDelaySeconds,
        @Schema(description = "Execution timeout in seconds", example = "60")
        int timeoutSeconds,
        @Schema(description = "Optional client-supplied idempotency key")
        String idempotencyKey,
        @Schema(description = "Job creator summary")
        JobOwnerResponse createdBy,
        @Schema(description = "Creation timestamp (UTC)")
        Instant createdAt,
        @Schema(description = "Last modification timestamp (UTC)")
        Instant updatedAt
) {
}
