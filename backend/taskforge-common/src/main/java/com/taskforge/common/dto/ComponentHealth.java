package com.taskforge.common.dto;

/**
 * Health check status for an individual infrastructure dependency.
 */
public record ComponentHealth(
        String status,
        String detail
) {
}
