package com.taskforge.controlplane.dto.job;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskforge.common.model.BackoffStrategy;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.ScheduleType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Request payload for creating a new job definition.
 */
@Schema(description = "Request payload to create a new job")
public record CreateJobRequest(
        @NotBlank(message = "Job name is required")
        @Size(min = 2, max = 150, message = "Job name must be between 2 and 150 characters")
        @Schema(description = "Human-readable job name", example = "send-daily-digest-webhook")
        String name,

        @Size(max = 2000, message = "Description must not exceed 2000 characters")
        @Schema(description = "Optional description of what the job does")
        String description,

        @NotNull(message = "Job type is required")
        @Schema(description = "Allow-listed job handler type")
        JobType jobType,

        @Schema(description = "Handler-specific JSON object payload; defaults to {}")
        JsonNode payload,

        @Schema(description = "Scheduling priority; defaults to NORMAL")
        JobPriority priority,

        @NotNull(message = "Schedule type is required")
        @Schema(description = "Schedule mode (ONCE, INTERVAL, CRON)")
        ScheduleType scheduleType,

        @Size(max = 100, message = "Cron expression must not exceed 100 characters")
        @Schema(description = "Spring 6-field or standard 5-field cron expression (required for CRON)", example = "0 0 8 * * *")
        String cronExpression,

        @Min(value = 1, message = "Interval seconds must be at least 1")
        @Max(value = 31536000, message = "Interval seconds must not exceed 31536000")
        @Schema(description = "Interval in seconds (required for INTERVAL)", example = "300")
        Integer intervalSeconds,

        @Size(max = 64, message = "Timezone must not exceed 64 characters")
        @Schema(description = "IANA timezone ID; defaults to UTC", example = "UTC")
        String timezone,

        @Schema(description = "Target run timestamp for ONCE schedules; defaults to current UTC time")
        Instant nextRunAt,

        @Min(value = 0, message = "Max retries must be 0 or greater")
        @Max(value = 20, message = "Max retries must not exceed 20")
        @Schema(description = "Maximum retry attempts; defaults to 3", example = "3")
        Integer maxRetries,

        @Schema(description = "Retry backoff strategy; defaults to EXPONENTIAL_JITTER")
        BackoffStrategy backoffStrategy,

        @Min(value = 1, message = "Initial retry delay must be at least 1 second")
        @Max(value = 86400, message = "Initial retry delay must not exceed 86400 seconds")
        @Schema(description = "Initial retry delay in seconds; defaults to 10", example = "10")
        Integer initialRetryDelaySeconds,

        @Min(value = 1, message = "Timeout must be at least 1 second")
        @Max(value = 86400, message = "Timeout must not exceed 86400 seconds")
        @Schema(description = "Execution timeout in seconds; defaults to 60", example = "60")
        Integer timeoutSeconds,

        @Size(max = 128, message = "Idempotency key must not exceed 128 characters")
        @Schema(description = "Optional deduplication key scoped to the authenticated user")
        String idempotencyKey
) {
}
