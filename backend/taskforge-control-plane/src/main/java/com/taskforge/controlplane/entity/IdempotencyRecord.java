package com.taskforge.controlplane.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * API-level request deduplication cache.
 *
 * <p>When a client sends a {@code Idempotency-Key} header the Control Plane:
 * <ol>
 *   <li>Checks whether a matching {@code IdempotencyRecord} already exists.</li>
 *   <li>If yes: returns the cached {@code responseBody} with the original HTTP status.</li>
 *   <li>If no: processes the request, then stores the result here before responding.</li>
 * </ol>
 * Records expire after a TTL and are periodically pruned by a cleanup task (Phase 5+).
 */
@Entity
@Table(name = "idempotency_records")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IdempotencyRecord {

    /** The raw value of the {@code Idempotency-Key} request header. */
    @Id
    @Column(name = "idempotency_key", length = 255)
    private String idempotencyKey;

    /** SHA-256 of method+path+request-body — detects changed payloads on same key. */
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "response_body", columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "http_status", nullable = false)
    private int httpStatus;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
