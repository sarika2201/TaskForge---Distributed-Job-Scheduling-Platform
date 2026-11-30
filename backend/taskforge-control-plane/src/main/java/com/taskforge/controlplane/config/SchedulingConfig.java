package com.taskforge.controlplane.config;

import com.taskforge.controlplane.scheduler.SchedulerProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Enables Spring scheduling and binds {@link SchedulerProperties}.
 * Can be disabled in tests or API-only nodes via {@code taskforge.scheduler.enabled=false}.
 */
@Configuration
@EnableScheduling
@EnableKafka
@EnableConfigurationProperties(SchedulerProperties.class)
@ConditionalOnProperty(prefix = "taskforge.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
