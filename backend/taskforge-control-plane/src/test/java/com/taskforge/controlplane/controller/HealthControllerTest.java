package com.taskforge.controlplane.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskforge.common.dto.ComponentHealth;
import com.taskforge.common.dto.HealthStatusResponse;
import com.taskforge.controlplane.config.SecurityConfig;
import com.taskforge.controlplane.service.InfrastructureHealthService;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HealthController.class)
@Import(SecurityConfig.class)
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InfrastructureHealthService healthService;

    @Test
    void returnsOkWhenAllDependenciesAreUp() throws Exception {
        when(healthService.checkHealth()).thenReturn(new HealthStatusResponse(
                "taskforge-control-plane",
                "UP",
                Instant.now(),
                Map.of(
                        "postgres", new ComponentHealth("UP", "PostgreSQL connection valid"),
                        "redis", new ComponentHealth("UP", "Redis responded with PONG"),
                        "kafka", new ComponentHealth("UP", "Kafka cluster reachable"))));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("taskforge-control-plane"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.postgres.status").value("UP"));
    }

    @Test
    void returnsServiceUnavailableWhenAnyDependencyIsDown() throws Exception {
        when(healthService.checkHealth()).thenReturn(new HealthStatusResponse(
                "taskforge-control-plane",
                "DEGRADED",
                Instant.now(),
                Map.of(
                        "postgres", new ComponentHealth("UP", "PostgreSQL connection valid"),
                        "redis", new ComponentHealth("DOWN", "Redis unreachable"),
                        "kafka", new ComponentHealth("UP", "Kafka cluster reachable"))));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DEGRADED"))
                .andExpect(jsonPath("$.components.redis.status").value("DOWN"));
    }

    @Test
    void rejectsUnauthenticatedAccessToProtectedRoutes() throws Exception {
        mockMvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isForbidden());
    }
}
