package com.taskforge.controlplane.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskforge.common.dto.ComponentHealth;
import com.taskforge.common.dto.HealthStatusResponse;
import com.taskforge.controlplane.config.SecurityConfig;
import com.taskforge.controlplane.security.SecurityErrorHandlers;
import com.taskforge.controlplane.security.jwt.JwtAuthenticationFilter;
import com.taskforge.controlplane.service.InfrastructureHealthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, SecurityErrorHandlers.class})
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InfrastructureHealthService healthService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @BeforeEach
    void passThroughJwtFilter() throws Exception {
        doAnswer(invocation -> {
            ((FilterChain) invocation.getArgument(2)).doFilter(
                    (ServletRequest) invocation.getArgument(0), (ServletResponse) invocation.getArgument(1));
            return null;
        }).when(jwtAuthenticationFilter).doFilter(any(), any(), any());
    }

    @Test
    void returnsOkWhenAllDependenciesAreUp() throws Exception {
        when(healthService.checkHealth()).thenReturn(new HealthStatusResponse(
                "taskforge-control-plane", "UP", Instant.now(), Map.of(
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
                "taskforge-control-plane", "DEGRADED", Instant.now(), Map.of(
                        "postgres", new ComponentHealth("UP", "PostgreSQL connection valid"),
                        "redis", new ComponentHealth("DOWN", "Redis unreachable"),
                        "kafka", new ComponentHealth("UP", "Kafka cluster reachable"))));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DEGRADED"))
                .andExpect(jsonPath("$.components.redis.status").value("DOWN"));
    }

    @Test
    void returnsJsonUnauthorizedForProtectedRoutesWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
    }
}
