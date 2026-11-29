package com.taskforge.worker.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskforge.common.dto.ComponentHealth;
import com.taskforge.common.dto.HealthStatusResponse;
import com.taskforge.worker.config.WorkerSecurityConfig;
import com.taskforge.worker.service.WorkerInfrastructureHealthService;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(WorkerHealthController.class)
@Import(WorkerSecurityConfig.class)
class WorkerHealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkerInfrastructureHealthService healthService;

    @Test
    void returnsOkWhenWorkerDependenciesAreUp() throws Exception {
        when(healthService.checkHealth()).thenReturn(new HealthStatusResponse(
                "taskforge-worker (worker-local-1)",
                "UP",
                Instant.now(),
                Map.of(
                        "postgres", new ComponentHealth("UP", "PostgreSQL connection valid"),
                        "redis", new ComponentHealth("UP", "Redis responded with PONG"),
                        "kafka", new ComponentHealth("UP", "Kafka cluster reachable"))));

        mockMvc.perform(get("/api/v1/worker/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.kafka.status").value("UP"));
    }
}
