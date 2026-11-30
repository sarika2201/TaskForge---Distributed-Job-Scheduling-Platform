package com.taskforge.controlplane.repository;

import com.taskforge.common.model.OutboxEventStatus;
import com.taskforge.controlplane.entity.OutboxEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Repository for OutboxEvent entity.
 *
 * The outbox pattern guarantees that every database write also produces a Kafka event —
 * without the two-phase-commit problems of distributed transactions.
 *
 * HOW IT WORKS:
 * 1. Business logic writes a row to outbox_events (same DB transaction as the main change).
 * 2. The OutboxRelay (a background scheduler, Phase 4) polls findPendingEventsForRelay.
 * 3. It publishes to Kafka and marks the event PUBLISHED.
 *
 * "FOR UPDATE SKIP LOCKED" is a PostgreSQL feature that lets multiple relay threads work
 * in parallel without stepping on each other — each thread locks and processes a different
 * set of rows, so there's no double-publishing.
 */
@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Finds PENDING outbox events that are ready to be relayed to Kafka.
     * Uses FOR UPDATE SKIP LOCKED so concurrent relay threads process different events.
     * This is a native query because SKIP LOCKED is a PostgreSQL extension not in JPQL.
     *
     * @param now   current timestamp — only events with nextAttemptAt <= now are returned
     * @param limit maximum events to fetch per relay cycle
     */
    @Query(value = "SELECT * FROM outbox_events WHERE " +
                   "(status = 'PENDING' AND next_attempt_at <= :now) OR " +
                   "(status = 'PUBLISHING' AND lease_expires_at <= :now) " +
                   "ORDER BY created_at ASC LIMIT :limit " +
                   "FOR UPDATE SKIP LOCKED",
           nativeQuery = true)
    List<OutboxEvent> findPendingEventsForRelay(@Param("now") Instant now,
                                                @Param("limit") int limit);

    @Modifying
    @Query("UPDATE OutboxEvent e SET e.status = com.taskforge.common.model.OutboxEventStatus.PUBLISHED, " +
           "e.publishedAt = :publishedAt, e.claimToken = null, e.leaseExpiresAt = null " +
           "WHERE e.id = :id AND e.status = com.taskforge.common.model.OutboxEventStatus.PUBLISHING " +
           "AND e.claimToken = :claimToken")
    int markPublished(@Param("id") UUID id, @Param("claimToken") UUID claimToken,
                      @Param("publishedAt") Instant publishedAt);

    @Modifying
    @Query("UPDATE OutboxEvent e SET e.status = com.taskforge.common.model.OutboxEventStatus.PENDING, " +
           "e.retryCount = e.retryCount + 1, e.nextAttemptAt = :nextAttemptAt, " +
           "e.claimToken = null, e.leaseExpiresAt = null " +
           "WHERE e.id = :id AND e.status = com.taskforge.common.model.OutboxEventStatus.PUBLISHING " +
           "AND e.claimToken = :claimToken")
    int reschedule(@Param("id") UUID id, @Param("claimToken") UUID claimToken,
                   @Param("nextAttemptAt") Instant nextAttemptAt);

    List<OutboxEvent> findByStatus(OutboxEventStatus status, Pageable pageable);
}
