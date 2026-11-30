package com.taskforge.controlplane.dto.worker;

import com.taskforge.common.model.JobType;
import com.taskforge.common.model.WorkerStatus;
import java.time.Instant;
import java.util.List;

public record WorkerResponse(String workerId, String hostname, WorkerStatus status,
        int concurrencyLimit, int activeExecutions, List<JobType> supportedJobTypes,
        Instant registeredAt, Instant lastHeartbeatAt) { }
