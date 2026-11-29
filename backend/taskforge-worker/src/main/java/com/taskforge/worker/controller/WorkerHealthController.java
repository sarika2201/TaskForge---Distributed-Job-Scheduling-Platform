package com.taskforge.worker.controller;

import com.taskforge.common.dto.HealthStatusResponse;
import com.taskforge.worker.service.WorkerInfrastructureHealthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Health check endpoint for the TaskForge Worker node.
 */
@RestController
@RequestMapping("/api/v1/worker/health")
@RequiredArgsConstructor
public class WorkerHealthController {

    private final WorkerInfrastructureHealthService healthService;

    @GetMapping
    public ResponseEntity<HealthStatusResponse> getHealth() {
        HealthStatusResponse response = healthService.checkHealth();
        HttpStatus status = "UP".equals(response.status())
                ? HttpStatus.OK
                : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(response);
    }
}
