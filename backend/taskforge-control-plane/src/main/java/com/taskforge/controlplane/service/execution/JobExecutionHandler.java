package com.taskforge.controlplane.service.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskforge.common.model.JobType;

/** A registered, allow-listed operation. Implementations must never interpret payload text as code. */
public interface JobExecutionHandler {
    JobType jobType();

    /** Validates and runs a bounded, typed operation, returning JSON-safe result data. */
    JsonNode execute(JsonNode payload) throws Exception;
}
