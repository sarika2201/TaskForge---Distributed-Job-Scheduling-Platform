package com.taskforge.controlplane.dto.job;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskforge.common.model.BackoffStrategy;
import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.ScheduleType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Partial update (PATCH) payload for modifying mutable job configuration.
 * Only non-null fields are applied.
 */
@Schema(description = "Partial update payload for job configuration")
public record UpdateJobRequest(
        @Size(min = 2, max = 150, message = "Job name must be between 2 and 150 characters")
        @Schema(description = "Updated job name")
        String name,

        @Size(max = 2000, message = "Description must not exceed 2000 characters")
        @Schema(description = "Updated job description")
        String description,

        @Schema(description = "Updated JSON object payload")
        JsonNode payload,

        @Schema(description = "Updated execution priority")
        JobPriority priority,

        @Schema(description = "Updated schedule mode")
        ScheduleType scheduleType,

        @Size(max = 100, message = "Cron expression must not exceed 100 characters")
        @Schema(description = "Updated cron expression")
        String cronExpression,

        @Min(value = 1, message = "Interval seconds must be at least 1")
        @Max(value = 31536000, message = "Interval seconds must not exceed 31536000")
        @Schema(description = "Updated interval in seconds")
        Integer intervalSeconds,

        @Size(max = 64, message = "Timezone must not exceed 64 characters")
        @Schema(description = "Updated IANA timezone ID")
        String timezone,

        @Schema(description = "Updated next run timestamp for ONCE schedules")
        Instant nextRunAt,

        @Min(value = 0, message = "Max retries must be 0 or greater")
        @Max(value = 20, message = "Max retries must not exceed 20")
        @Schema(description = "Updated max retry attempts")
        Integer maxRetries,

        @Schema(description = "Updated retry backoff strategy")
        BackoffStrategy backoffStrategy,

        @Min(value = 1, message = "Initial retry delay must be at least 1 second")
        @Max(value = 86400, message = "Initial retry delay must not exceed 86400 seconds")
        @Schema(description = "Updated initial retry delay in seconds")
        Integer initialRetryDelaySeconds,

        @Min(value = 1, message = "Timeout must be at least 1 second")
        @Max(value = 86400, message = "Timeout must not exceed 86400 seconds")
        @Schema(description = "Updated execution timeout in seconds")
        Integer timeoutSeconds
) {
}
