package com.taskforge.controlplane.repository;

import com.taskforge.controlplane.entity.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;

/**
 * Repository for IdempotencyRecord entity.
 *
 * Idempotency records prevent duplicate processing of the same client request.
 * When a client submits a request with an idempotency key:
 * 1. We check if the key exists in this table.
 * 2. If it does, we return the cached response without re-processing.
 * 3. If it doesn't, we process the request and save a record.
 *
 * deleteByExpiresAtBefore is called by a scheduled cleanup job that removes
 * stale idempotency records (typically older than 24 hours), keeping the table small.
 */
@Repository
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> {

    void deleteByExpiresAtBefore(Instant now);
}
