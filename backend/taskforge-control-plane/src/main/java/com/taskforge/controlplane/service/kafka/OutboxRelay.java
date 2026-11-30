package com.taskforge.controlplane.service.kafka;

import com.taskforge.common.model.OutboxEventStatus;
import com.taskforge.controlplane.entity.OutboxEvent;
import com.taskforge.controlplane.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * Reliably bridges committed outbox records to Kafka. A publish and its DB mark are not atomic:
 * a crash between them can cause a duplicate, so consumers must be idempotent.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "taskforge.kafka.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class OutboxRelay {
    private final OutboxEventRepository events;
    private final KafkaTemplate<String, String> kafka;
    private final Clock clock = Clock.systemUTC();

    @Value("${taskforge.kafka.outbox.batch-size:50}") private int batchSize;
    @Value("${taskforge.kafka.outbox.send-timeout-ms:5000}") private long sendTimeoutMs;
    @Value("${taskforge.kafka.outbox.retry-base-seconds:1}") private long retryBaseSeconds;
    @Value("${taskforge.kafka.outbox.retry-max-seconds:300}") private long retryMaxSeconds;

    @Scheduled(fixedDelayString = "${taskforge.kafka.outbox.poll-interval-ms:500}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> pending = events.findPendingEventsForRelay(Instant.now(clock), Math.max(1, batchSize));
        for (OutboxEvent event : pending) {
            try {
                kafka.send(event.getTopic(), event.getPartitionKey(), event.getPayload())
                        .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                event.setStatus(OutboxEventStatus.PUBLISHED);
                event.setPublishedAt(Instant.now(clock));
                events.save(event);
            } catch (Exception failure) {
                event.setRetryCount(event.getRetryCount() + 1);
                event.setNextAttemptAt(Instant.now(clock).plusSeconds(retryDelaySeconds(event.getRetryCount())));
                // Keep it PENDING: a temporary broker outage must never discard an execution.
                events.save(event);
                log.warn("Kafka publish failed for outbox event {}; retry {} scheduled", event.getId(),
                        event.getRetryCount(), failure);
                if (failure instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    long retryDelaySeconds(int retries) {
        int shift = Math.min(Math.max(0, retries - 1), 30);
        long delay;
        try { delay = Math.multiplyExact(retryBaseSeconds, 1L << shift); }
        catch (ArithmeticException ignored) { delay = retryMaxSeconds; }
        return Math.max(1, Math.min(delay, retryMaxSeconds));
    }
}
