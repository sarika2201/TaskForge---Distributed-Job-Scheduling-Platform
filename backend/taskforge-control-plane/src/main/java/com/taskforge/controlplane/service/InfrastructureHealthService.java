package com.taskforge.controlplane.service;

import com.taskforge.common.dto.ComponentHealth;
import com.taskforge.common.dto.HealthStatusResponse;
import java.sql.Connection;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.AdminClient;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Service;

/**
 * Probes PostgreSQL, Redis, and Kafka connectivity for Control-Plane readiness checks.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InfrastructureHealthService {

    private static final String UP = "UP";
    private static final String DOWN = "DOWN";

    private final DataSource dataSource;
    private final RedisConnectionFactory redisConnectionFactory;
    private final KafkaAdmin kafkaAdmin;

    public HealthStatusResponse checkHealth() {
        Map<String, ComponentHealth> components = new LinkedHashMap<>();
        components.put("postgres", checkPostgres());
        components.put("redis", checkRedis());
        components.put("kafka", checkKafka());

        boolean allUp = components.values().stream()
                .allMatch(component -> UP.equals(component.status()));

        return new HealthStatusResponse(
                "taskforge-control-plane",
                allUp ? UP : "DEGRADED",
                Instant.now(),
                components);
    }

    private ComponentHealth checkPostgres() {
        try (Connection connection = dataSource.getConnection()) {
            if (connection.isValid(2)) {
                return new ComponentHealth(UP, "PostgreSQL connection valid");
            }
            return new ComponentHealth(DOWN, "PostgreSQL validation failed");
        } catch (Exception ex) {
            log.warn("PostgreSQL health probe failed: {}", ex.getMessage());
            return new ComponentHealth(DOWN, "PostgreSQL unreachable");
        }
    }

    private ComponentHealth checkRedis() {
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            String pong = connection.ping();
            if ("PONG".equalsIgnoreCase(pong)) {
                return new ComponentHealth(UP, "Redis responded with PONG");
            }
            return new ComponentHealth(DOWN, "Unexpected Redis ping response");
        } catch (Exception ex) {
            log.warn("Redis health probe failed: {}", ex.getMessage());
            return new ComponentHealth(DOWN, "Redis unreachable");
        }
    }

    private ComponentHealth checkKafka() {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            String clusterId = client.describeCluster().clusterId().get(3, TimeUnit.SECONDS);
            return new ComponentHealth(UP, "Kafka cluster reachable (" + clusterId + ")");
        } catch (Exception ex) {
            log.warn("Kafka health probe failed: {}", ex.getMessage());
            return new ComponentHealth(DOWN, "Kafka cluster unreachable");
        }
    }
}
