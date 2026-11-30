package com.taskforge.worker.service;

import com.taskforge.common.model.WorkerStatus;
import com.taskforge.worker.dto.WorkerHeartbeatRequest;
import com.taskforge.worker.dto.WorkerRegistrationRequest;
import com.taskforge.worker.dto.WorkerStatusRequest;
import com.taskforge.worker.execution.WorkerExecutionProcessor;
import com.taskforge.worker.execution.WorkerJobHandlerRegistry;
import jakarta.annotation.PreDestroy;
import java.net.InetAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** Registers a worker and keeps its control-plane liveness and capacity record current. */
@Slf4j
@Service
public class WorkerRegistrationService {
    private final RestClient client;
    private final String workerId;
    private final String token;
    private final int concurrency;
    private final WorkerExecutionProcessor processor;
    private final WorkerJobHandlerRegistry handlers;
    private final AtomicBoolean registered = new AtomicBoolean();

    public WorkerRegistrationService(RestClient.Builder builder,
            @Value("${taskforge.control-plane-url:http://localhost:8080}") String controlPlaneUrl,
            @Value("${taskforge.worker.registration-token:}") String token,
            @Value("${taskforge.worker.id:${HOSTNAME:worker-local}}") String workerId,
            @Value("${taskforge.worker.concurrency:3}") int concurrency,
            WorkerExecutionProcessor processor, WorkerJobHandlerRegistry handlers) {
        this.client = builder.baseUrl(controlPlaneUrl).defaultHeader("X-Worker-Token", token).build();
        this.workerId = workerId; this.token = token; this.concurrency = concurrency;
        this.processor = processor; this.handlers = handlers;
    }

    @Scheduled(fixedDelayString = "${taskforge.worker.heartbeat-interval-ms:5000}",
            initialDelayString = "${taskforge.worker.heartbeat-initial-delay-ms:0}")
    public void registerAndHeartbeat() {
        if (token == null || token.isBlank()) {
            log.error("Worker registration is disabled because WORKER_REGISTRATION_TOKEN is empty");
            return;
        }
        try {
            if (!registered.get()) {
                client.post().uri("/api/v1/workers/register").body(registration()).retrieve().toBodilessEntity();
                registered.set(true);
                log.info("Worker {} registered with the control plane", workerId);
            }
            client.post().uri("/api/v1/workers/{workerId}/heartbeat", workerId)
                    .body(new WorkerHeartbeatRequest(processor.activeExecutionCount())).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            registered.set(false);
            log.warn("Worker {} registration/heartbeat failed; it will retry: {}", workerId, ex.getMessage());
        }
    }

    @PreDestroy
    public void beginGracefulShutdown() {
        processor.beginDraining();
        if (!registered.get() || token == null || token.isBlank()) return;
        try {
            client.put().uri("/api/v1/workers/{workerId}/status", workerId)
                    .body(new WorkerStatusRequest(WorkerStatus.DRAINING)).retrieve().toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not mark worker {} as draining during shutdown: {}", workerId, ex.getMessage());
        }
    }

    private WorkerRegistrationRequest registration() {
        String hostname;
        try { hostname = InetAddress.getLocalHost().getHostName(); }
        catch (Exception ex) { hostname = workerId; }
        return new WorkerRegistrationRequest(workerId, hostname, Math.max(1, concurrency),
                processor.activeExecutionCount(), handlers.supportedJobTypes());
    }
}
