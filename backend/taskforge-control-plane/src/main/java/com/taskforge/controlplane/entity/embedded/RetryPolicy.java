package com.taskforge.controlplane.entity.embedded;

import com.taskforge.common.model.BackoffStrategy;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Embedded retry policy for a {@link com.taskforge.controlplane.entity.Job}.
 *
 * <p>Stored as columns on the {@code jobs} table (no extra join required).
 * Backoff is computed by the scheduling engine in Phase 3.
 */
@Embeddable
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RetryPolicy {

    @Column(name = "max_retries", nullable = false)
    private int maxRetries;

    @Enumerated(EnumType.STRING)
    @Column(name = "backoff_strategy", nullable = false, length = 30)
    private BackoffStrategy backoffStrategy;

    @Column(name = "initial_retry_delay_seconds", nullable = false)
    private int initialRetryDelaySeconds;

    @Column(name = "timeout_seconds", nullable = false)
    private int timeoutSeconds;
}
