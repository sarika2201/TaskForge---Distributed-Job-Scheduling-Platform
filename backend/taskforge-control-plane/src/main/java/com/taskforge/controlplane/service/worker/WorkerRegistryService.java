package com.taskforge.controlplane.service.worker;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.WorkerStatus;
import com.taskforge.controlplane.dto.worker.WorkerHeartbeatRequest;
import com.taskforge.controlplane.dto.worker.WorkerRegistrationRequest;
import com.taskforge.controlplane.dto.worker.WorkerResponse;
import com.taskforge.controlplane.entity.WorkerHeartbeat;
import com.taskforge.controlplane.entity.WorkerNode;
import com.taskforge.controlplane.repository.WorkerHeartbeatRepository;
import com.taskforge.controlplane.repository.WorkerNodeRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class WorkerRegistryService {
    private final WorkerNodeRepository workers;
    private final WorkerHeartbeatRepository heartbeats;
    private final ObjectMapper mapper;

    @Value("${taskforge.worker.heartbeat-timeout-seconds:30}")
    private long heartbeatTimeoutSeconds;

    @Transactional
    public WorkerResponse register(WorkerRegistrationRequest request) {
        WorkerNode worker = workers.findById(request.workerId()).orElseGet(() -> WorkerNode.builder()
                .workerId(request.workerId()).hostname(request.hostname()).build());
        worker.setHostname(request.hostname());
        worker.setConcurrencyLimit(request.concurrencyLimit());
        worker.setActiveExecutions(request.activeExecutions());
        worker.setSupportedJobTypes(serializeTypes(request));
        worker.setStatus(WorkerStatus.UP);
        worker.setLastHeartbeatAt(Instant.now());
        workers.save(worker);
        heartbeats.save(WorkerHeartbeat.builder().worker(worker).activeExecutions(request.activeExecutions()).build());
        return response(worker);
    }

    @Transactional
    public WorkerResponse heartbeat(String workerId, WorkerHeartbeatRequest request) {
        WorkerNode worker = workers.findById(workerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Worker is not registered"));
        worker.setActiveExecutions(request.activeExecutions());
        worker.setLastHeartbeatAt(Instant.now());
        if (worker.getStatus() == WorkerStatus.DOWN) worker.setStatus(WorkerStatus.UP);
        heartbeats.save(WorkerHeartbeat.builder().worker(worker).activeExecutions(request.activeExecutions()).build());
        return response(workers.save(worker));
    }

    @Transactional
    public WorkerResponse updateStatus(String workerId, WorkerStatus status) {
        WorkerNode worker = workers.findById(workerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Worker is not registered"));
        worker.setStatus(status);
        return response(workers.save(worker));
    }

    @Transactional(readOnly = true)
    public List<WorkerResponse> listWorkers() {
        return workers.findAll().stream().map(this::response).toList();
    }

    @Scheduled(fixedDelayString = "${taskforge.worker.eviction-interval-ms:10000}")
    @Transactional
    public void markUnavailableWorkersDown() {
        Instant staleBefore = Instant.now().minusSeconds(Math.max(1, heartbeatTimeoutSeconds));
        workers.findByLastHeartbeatAtBefore(staleBefore).stream()
                .filter(worker -> worker.getStatus() != WorkerStatus.DOWN)
                .forEach(worker -> {
                    worker.setStatus(WorkerStatus.DOWN);
                    workers.save(worker);
                });
    }

    private String serializeTypes(WorkerRegistrationRequest request) {
        try { return mapper.writeValueAsString(request.supportedJobTypes()); }
        catch (JsonProcessingException ex) { throw new IllegalArgumentException("Could not serialize worker capabilities", ex); }
    }

    private WorkerResponse response(WorkerNode worker) {
        List<com.taskforge.common.model.JobType> supported;
        try {
            supported = mapper.readerForListOf(com.taskforge.common.model.JobType.class)
                    .readValue(worker.getSupportedJobTypes());
        } catch (Exception ex) { supported = List.of(); }
        WorkerStatus reported = worker.getLastHeartbeatAt() == null
                || worker.getLastHeartbeatAt().isBefore(Instant.now().minusSeconds(Math.max(1, heartbeatTimeoutSeconds)))
                ? WorkerStatus.DOWN : worker.getStatus();
        return new WorkerResponse(worker.getWorkerId(), worker.getHostname(), reported,
                worker.getConcurrencyLimit(), worker.getActiveExecutions(), supported,
                worker.getRegisteredAt(), worker.getLastHeartbeatAt());
    }
}
