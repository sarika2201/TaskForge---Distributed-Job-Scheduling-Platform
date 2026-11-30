package com.taskforge.common.model;

/**
 * Status of an {@code OutboxEvent} record during the relay lifecycle.
 */
public enum OutboxEventStatus {
    /** Waiting to be picked up and published to Kafka. */
    PENDING,
    /** Temporarily claimed by one relay; expired claims can be safely recovered. */
    PUBLISHING,
    /** Successfully published to the Kafka topic. */
    PUBLISHED,
    /** Publishing failed permanently (after relay exhaustion). */
    FAILED
}
