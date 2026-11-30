package com.taskforge.controlplane.service.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.taskforge.common.model.JobType;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Safe built-ins validate and normalize requests; no payload can select code or a shell command. */
public class PredefinedJobHandlers {
    @Component
    public static class EmailNotification implements JobExecutionHandler {
        public JobType jobType() { return JobType.EMAIL_NOTIFICATION; }
        public JsonNode execute(JsonNode p) {
            requireObject(p);
            requireText(p, "to"); requireText(p, "subject"); requireText(p, "body");
            return accepted("EMAIL_NOTIFICATION");
        }
    }

    @Component
    public static class ReportGeneration implements JobExecutionHandler {
        public JobType jobType() { return JobType.REPORT_GENERATION; }
        public JsonNode execute(JsonNode p) {
            requireObject(p); requireText(p, "reportType");
            if (p.has("parameters") && !p.get("parameters").isObject()) throw new IllegalArgumentException("parameters must be an object");
            ObjectNode result = accepted("REPORT_GENERATION");
            result.put("reportType", p.get("reportType").asText());
            return result;
        }
    }

    @Component
    public static class DataProcessing implements JobExecutionHandler {
        public JobType jobType() { return JobType.DATA_PROCESSING; }
        public JsonNode execute(JsonNode p) {
            requireObject(p); requireText(p, "operation");
            String operation = p.get("operation").asText();
            if (!Set.of("COUNT", "SUM").contains(operation)) throw new IllegalArgumentException("operation must be COUNT or SUM");
            JsonNode values = p.get("values");
            if (values == null || !values.isArray()) throw new IllegalArgumentException("values must be an array");
            ObjectNode result = accepted("DATA_PROCESSING");
            result.put("operation", operation);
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
    }

    @Component
    public static class WebhookDelivery implements JobExecutionHandler {
        public JobType jobType() { return JobType.WEBHOOK_DELIVERY; }
        public JsonNode execute(JsonNode p) {
            requireObject(p); requireText(p, "url");
            String url = p.get("url").asText();
            if (!url.startsWith("https://")) throw new IllegalArgumentException("url must use HTTPS");
            if (p.has("body") && !p.get("body").isObject()) throw new IllegalArgumentException("body must be an object");
            return accepted("WEBHOOK_DELIVERY");
        }
    }

    private static void requireObject(JsonNode p) {
        if (p == null || !p.isObject()) throw new IllegalArgumentException("payload must be a JSON object");
    }
    private static void requireText(JsonNode p, String field) {
        JsonNode value = p.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) throw new IllegalArgumentException(field + " must be a non-empty string");
    }
    private static ObjectNode accepted(String type) {
        ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("operation", type);
        result.put("accepted", true);
        return result;
    }
}
