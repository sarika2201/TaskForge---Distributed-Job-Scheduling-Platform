package com.taskforge.common.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Shared infrastructure health-check response DTO across TaskForge services.
 */
public record HealthStatusResponse(
        String service,
        String status,
        Instant timestamp,
        Map<String, ComponentHealth> components
) {
}
