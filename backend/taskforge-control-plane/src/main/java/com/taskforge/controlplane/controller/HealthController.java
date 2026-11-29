package com.taskforge.controlplane.controller;

import com.taskforge.common.dto.HealthStatusResponse;
import com.taskforge.controlplane.service.InfrastructureHealthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public infrastructure health endpoint for the Control Plane.
 */
@RestController
@RequestMapping("/api/v1/health")
@RequiredArgsConstructor
public class HealthController {

    private final InfrastructureHealthService healthService;

    @GetMapping
    public ResponseEntity<HealthStatusResponse> getHealth() {
        HealthStatusResponse response = healthService.checkHealth();
        HttpStatus status = "UP".equals(response.status())
                ? HttpStatus.OK
                : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(response);
    }
}
