package com.taskforge.controlplane.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.taskforge.controlplane.dto.worker.WorkerRegistrationRequest;
import com.taskforge.controlplane.service.worker.WorkerRegistryService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

class WorkerManagementControllerTest {
    private final WorkerRegistryService service = mock(WorkerRegistryService.class);
    private final WorkerManagementController controller = new WorkerManagementController(service);

    @Test
    void rejectsWorkerRegistrationWithoutTheSharedToken() {
        ReflectionTestUtils.setField(controller, "registrationToken", "secret-token");
        var request = new WorkerRegistrationRequest("worker-a", "host-a", 1, 0, List.of());

        var response = controller.register("wrong-token", request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(service);
    }
}
