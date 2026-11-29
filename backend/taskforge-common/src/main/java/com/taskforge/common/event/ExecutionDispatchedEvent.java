package com.taskforge.common.event;

import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobType;
import java.time.Instant;
import java.util.UUID;

/**
 * Outbox-published event notifying workers that a job execution is ready to be claimed.
 */
public record ExecutionDispatchedEvent(
        UUID eventId,
        UUID executionId,
        UUID jobId,
        JobType jobType,
        JobPriority priority,
        int attemptCount,
        int timeoutSeconds,
        String payloadJson,
        Instant dispatchedAt
) {
}
