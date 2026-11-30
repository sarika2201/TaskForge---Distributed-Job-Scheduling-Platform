package com.taskforge.controlplane.service.execution;

import com.taskforge.common.model.JobType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Resolves handlers only from the application's registered allow-list. */
@Component
public class JobExecutionHandlerRegistry {
    private final Map<JobType, JobExecutionHandler> handlers = new EnumMap<>(JobType.class);

    public JobExecutionHandlerRegistry(List<JobExecutionHandler> registeredHandlers) {
        for (JobExecutionHandler handler : registeredHandlers) {
            if (handlers.putIfAbsent(handler.jobType(), handler) != null) {
                throw new IllegalStateException("Duplicate handler for job type " + handler.jobType());
            }
        }
    }

    public JobExecutionHandler get(JobType type) {
        JobExecutionHandler handler = handlers.get(type);
        if (handler == null) {
            throw new IllegalArgumentException("No handler registered for job type " + type);
        }
        return handler;
    }
}
