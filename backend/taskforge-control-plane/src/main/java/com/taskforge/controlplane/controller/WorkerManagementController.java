package com.taskforge.controlplane.controller;

import com.taskforge.common.model.WorkerStatus;
import com.taskforge.controlplane.dto.worker.WorkerHeartbeatRequest;
import com.taskforge.controlplane.dto.worker.WorkerRegistrationRequest;
import com.taskforge.controlplane.dto.worker.WorkerResponse;
import com.taskforge.controlplane.dto.worker.WorkerStatusRequest;
import com.taskforge.controlplane.service.worker.WorkerRegistryService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Worker self-service endpoints use a shared registration token; listing requires an admin JWT. */
@RestController
@RequestMapping("/api/v1/workers")
@RequiredArgsConstructor
public class WorkerManagementController {
    private static final String TOKEN_HEADER = "X-Worker-Token";
    private final WorkerRegistryService workers;

    @Value("${taskforge.worker.registration-token:}")
    private String registrationToken;

    @PostMapping("/register")
    public ResponseEntity<WorkerResponse> register(@RequestHeader(name = TOKEN_HEADER, required = false) String token,
            @Valid @RequestBody WorkerRegistrationRequest request) {
        if (!authorized(token)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        return ResponseEntity.ok(workers.register(request));
    }

    @PostMapping("/{workerId}/heartbeat")
    public ResponseEntity<WorkerResponse> heartbeat(@RequestHeader(name = TOKEN_HEADER, required = false) String token,
            @PathVariable String workerId, @Valid @RequestBody WorkerHeartbeatRequest request) {
        if (!authorized(token)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        return ResponseEntity.ok(workers.heartbeat(workerId, request));
    }

    @PutMapping("/{workerId}/status")
    public ResponseEntity<WorkerResponse> updateStatus(@RequestHeader(name = TOKEN_HEADER, required = false) String token,
            @PathVariable String workerId, @Valid @RequestBody WorkerStatusRequest request) {
        if (!authorized(token)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        return ResponseEntity.ok(workers.updateStatus(workerId, request.status()));
    }

    @GetMapping
    public List<WorkerResponse> listWorkers() { return workers.listWorkers(); }

    private boolean authorized(String token) {
        return token != null && !registrationToken.isBlank()
                && MessageDigest.isEqual(registrationToken.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8));
    }
}
