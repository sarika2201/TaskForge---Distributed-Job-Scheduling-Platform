package com.taskforge.worker.dto;

import com.taskforge.common.model.JobType;
import java.util.List;

public record WorkerRegistrationRequest(String workerId, String hostname, int concurrencyLimit,
        int activeExecutions, List<JobType> supportedJobTypes) { }
