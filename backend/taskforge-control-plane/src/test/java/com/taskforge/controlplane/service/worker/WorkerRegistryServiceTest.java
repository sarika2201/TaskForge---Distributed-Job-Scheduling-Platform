package com.taskforge.controlplane.service.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.JobType;
import com.taskforge.common.model.WorkerStatus;
import com.taskforge.controlplane.dto.worker.WorkerHeartbeatRequest;
import com.taskforge.controlplane.dto.worker.WorkerRegistrationRequest;
import com.taskforge.controlplane.entity.WorkerNode;
import com.taskforge.controlplane.repository.WorkerHeartbeatRepository;
import com.taskforge.controlplane.repository.WorkerNodeRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WorkerRegistryServiceTest {
    private final WorkerNodeRepository workers = mock(WorkerNodeRepository.class);
    private final WorkerHeartbeatRepository heartbeats = mock(WorkerHeartbeatRepository.class);
    private final WorkerRegistryService service = new WorkerRegistryService(workers, heartbeats, new ObjectMapper());

    @Test
    void registersWorkerAndRecordsHeartbeat() {
        when(workers.findById("worker-a")).thenReturn(Optional.empty());
        when(workers.save(any())).thenAnswer(call -> call.getArgument(0));
        var request = new WorkerRegistrationRequest("worker-a", "host-a", 4, 1,
                List.of(JobType.DATA_PROCESSING, JobType.EMAIL_NOTIFICATION));

        var response = service.register(request);

        assertThat(response.workerId()).isEqualTo("worker-a");
        assertThat(response.status()).isEqualTo(WorkerStatus.UP);
        assertThat(response.concurrencyLimit()).isEqualTo(4);
        assertThat(response.activeExecutions()).isEqualTo(1);
        assertThat(response.supportedJobTypes()).containsExactlyElementsOf(request.supportedJobTypes());
        verify(heartbeats).save(any());
    }

    @Test
    void heartbeatRefreshesAvailabilityAndLoad() {
        WorkerNode node = WorkerNode.builder().workerId("worker-a").hostname("host-a")
                .status(WorkerStatus.DOWN).concurrencyLimit(2).activeExecutions(0).supportedJobTypes("[]").build();
        when(workers.findById("worker-a")).thenReturn(Optional.of(node));
        when(workers.save(any())).thenAnswer(call -> call.getArgument(0));

        var response = service.heartbeat("worker-a", new WorkerHeartbeatRequest(1));

        assertThat(response.status()).isEqualTo(WorkerStatus.UP);
        assertThat(response.activeExecutions()).isEqualTo(1);
        assertThat(response.lastHeartbeatAt()).isNotNull();
        verify(heartbeats).save(any());
    }
}
