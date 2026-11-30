package com.taskforge.controlplane.service.kafka;

import com.taskforge.common.model.OutboxEventStatus;
import com.taskforge.controlplane.entity.OutboxEvent;
import com.taskforge.controlplane.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps database claim/ack transactions short; Kafka I/O happens outside these transactions. */
@Service
@RequiredArgsConstructor
public class OutboxClaimService {
    private final OutboxEventRepository events;
    private final Clock clock = Clock.systemUTC();
    @Value("${taskforge.kafka.outbox.claim-lease-seconds:60}") private long claimLeaseSeconds;

    @Transactional
    public List<OutboxClaim> claimBatch(int requestedLimit) {
        Instant now = Instant.now(clock);
        List<OutboxEvent> batch = events.findPendingEventsForRelay(now, Math.max(1, requestedLimit));
        return batch.stream().map(event -> {
            UUID token = UUID.randomUUID();
            event.setStatus(OutboxEventStatus.PUBLISHING);
            event.setClaimToken(token);
            event.setLeaseExpiresAt(now.plusSeconds(Math.max(10, claimLeaseSeconds)));
            events.save(event);
            return new OutboxClaim(event.getId(), token, event.getTopic(), event.getPartitionKey(),
                    event.getPayload(), event.getRetryCount());
        }).toList();
    }

    @Transactional
    public boolean markPublished(OutboxClaim claim) {
        return events.markPublished(claim.id(), claim.token(), Instant.now(clock)) == 1;
    }

    @Transactional
    public boolean reschedule(OutboxClaim claim, long delaySeconds) {
        return events.reschedule(claim.id(), claim.token(),
                Instant.now(clock).plusSeconds(Math.max(1, delaySeconds))) == 1;
    }
}
