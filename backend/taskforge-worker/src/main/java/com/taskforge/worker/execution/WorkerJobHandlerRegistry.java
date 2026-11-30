package com.taskforge.worker.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.taskforge.common.model.JobType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Explicit registry for supported task types; there is no reflective or script-based dispatch. */
@Component
public class WorkerJobHandlerRegistry {
    private final Map<JobType, WorkerJobHandler> handlers = new EnumMap<>(JobType.class);

    public WorkerJobHandlerRegistry() {
        register(JobType.EMAIL_NOTIFICATION, this::email);
        register(JobType.REPORT_GENERATION, this::report);
        register(JobType.DATA_PROCESSING, this::dataProcessing);
        register(JobType.WEBHOOK_DELIVERY, this::webhook);
    }

    public ObjectNode execute(JobType type, JsonNode payload) {
        WorkerJobHandler handler = handlers.get(type);
        if (handler == null) throw new IllegalArgumentException("Unsupported job type: " + type);
        return handler.execute(payload);
    }

    public List<JobType> supportedJobTypes() { return List.copyOf(handlers.keySet()); }

    private void register(JobType type, java.util.function.Function<JsonNode, ObjectNode> operation) {
        WorkerJobHandler previous = handlers.putIfAbsent(type, new WorkerJobHandler() {
            public JobType jobType() { return type; }
            public ObjectNode execute(JsonNode payload) { return operation.apply(payload); }
        });
        if (previous != null) throw new IllegalStateException("Duplicate handler for " + type);
    }

    private ObjectNode email(JsonNode payload) {
        requireText(payload, "to"); requireText(payload, "subject"); requireText(payload, "body");
        return accepted("EMAIL_NOTIFICATION");
    }
    private ObjectNode report(JsonNode payload) {
        requireText(payload, "reportType");
        if (payload.has("parameters") && !payload.get("parameters").isObject()) throw new IllegalArgumentException("parameters must be an object");
        ObjectNode result = accepted("REPORT_GENERATION"); result.put("reportType", payload.get("reportType").asText()); return result;
    }
    private ObjectNode dataProcessing(JsonNode payload) {
        requireText(payload, "operation");
        String operation = payload.get("operation").asText();
        if (!Set.of("COUNT", "SUM").contains(operation)) throw new IllegalArgumentException("operation must be COUNT or SUM");
        JsonNode values = payload.get("values");
        if (values == null || !values.isArray()) throw new IllegalArgumentException("values must be an array");
        ObjectNode result = accepted("DATA_PROCESSING"); result.put("operation", operation);
        if (operation.equals("COUNT")) result.put("value", values.size());
        else {
            double sum = 0;
            for (JsonNode value : values) {
                if (!value.isNumber()) throw new IllegalArgumentException("SUM values must all be numbers");
                sum += value.asDouble();
            }
            result.put("value", sum);
        }
        return result;
    }
    private ObjectNode webhook(JsonNode payload) {
        requireText(payload, "url");
        if (!payload.get("url").asText().startsWith("https://")) throw new IllegalArgumentException("url must use HTTPS");
        if (payload.has("body") && !payload.get("body").isObject()) throw new IllegalArgumentException("body must be an object");
        return accepted("WEBHOOK_DELIVERY");
    }
    private void requireText(JsonNode payload, String name) {
        JsonNode value = payload.get(name);
        if (value == null || !value.isTextual() || value.asText().isBlank()) throw new IllegalArgumentException(name + " must be a non-empty string");
    }
    private ObjectNode accepted(String operation) {
        ObjectNode node = JsonNodeFactory.instance.objectNode(); node.put("operation", operation); node.put("accepted", true); return node;
    }
}
