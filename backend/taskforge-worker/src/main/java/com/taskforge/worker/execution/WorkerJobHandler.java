package com.taskforge.worker.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.taskforge.common.model.JobType;

/** Typed allow-listed worker operation. Payload contents are never interpreted as code or commands. */
public interface WorkerJobHandler {
    JobType jobType();
    ObjectNode execute(JsonNode payload);
}
