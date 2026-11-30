package com.taskforge.controlplane.service.kafka;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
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
    private final OutboxClaimService claims;
    private final KafkaTemplate<String, String> kafka;

    @Value("${taskforge.kafka.outbox.batch-size:50}") private int batchSize;
    @Value("${taskforge.kafka.outbox.send-timeout-ms:5000}") private long sendTimeoutMs;
    @Value("${taskforge.kafka.outbox.retry-base-seconds:1}") private long retryBaseSeconds;
    @Value("${taskforge.kafka.outbox.retry-max-seconds:300}") private long retryMaxSeconds;

    @Scheduled(fixedDelayString = "${taskforge.kafka.outbox.poll-interval-ms:500}")
    public void publishPending() {
        List<OutboxClaim> pending = claims.claimBatch(Math.max(1, batchSize));
        for (OutboxClaim claim : pending) {
            try {
                kafka.send(claim.topic(), claim.key(), claim.payload())
                        .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
                if (!claims.markPublished(claim)) {
                    log.warn("Kafka acknowledged outbox event {}, but its claim expired before status update", claim.id());
                }
            } catch (Exception failure) {
                claims.reschedule(claim, retryDelaySeconds(claim.retryCount() + 1));
                log.warn("Kafka publish failed for outbox event {}; retry {} scheduled", claim.id(),
                        claim.retryCount() + 1, failure);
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
