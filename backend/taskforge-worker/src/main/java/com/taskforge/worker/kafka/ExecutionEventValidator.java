package com.taskforge.worker.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.event.ExecutionDispatchedEvent;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Validates the event envelope before any database state is changed. */
@Component
public class ExecutionEventValidator {
    private final ObjectMapper mapper;
    public ExecutionEventValidator(ObjectMapper mapper) { this.mapper = mapper; }

    public JsonNode validate(ExecutionDispatchedEvent event) {
        if (event == null || event.eventId() == null || event.executionId() == null || event.jobId() == null
                || event.jobType() == null || event.priority() == null || event.dispatchedAt() == null
                || event.attemptCount() < 0 || event.timeoutSeconds() < 1 || event.timeoutSeconds() > 86400) {
            throw new IllegalArgumentException("Invalid execution event envelope");
        }
        try { UUID.fromString(event.executionId().toString()); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Invalid execution ID", ex); }
        try {
            JsonNode payload = mapper.readTree(event.payloadJson() == null ? "{}" : event.payloadJson());
            if (payload == null || !payload.isObject()) throw new IllegalArgumentException("Execution payload must be a JSON object");
            return payload;
        } catch (java.io.IOException ex) {
            throw new IllegalArgumentException("Execution payload is not valid JSON", ex);
        }
    }
}
