package com.taskforge.controlplane.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Enables Spring Data JPA auditing so that @CreatedDate and @LastModifiedDate
 * are automatically populated on entities that use @EntityListeners(AuditingEntityListener.class).
 *
 * This is a lightweight configuration class — no beans are needed beyond enabling the feature.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {
}
