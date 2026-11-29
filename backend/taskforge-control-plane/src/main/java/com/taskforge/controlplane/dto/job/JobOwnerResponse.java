package com.taskforge.controlplane.dto.job;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Minimal safe projection of the job owner. Never exposes email, password hash, or internal fields.
 */
@Schema(description = "Summary of the user who owns a job")
public record JobOwnerResponse(
        @Schema(description = "Owner user ID")
        UUID id,
        @Schema(description = "Owner username", example = "alice")
        String username
) {
}
