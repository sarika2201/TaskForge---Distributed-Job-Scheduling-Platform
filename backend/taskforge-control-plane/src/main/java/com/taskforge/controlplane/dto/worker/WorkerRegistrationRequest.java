package com.taskforge.controlplane.dto.worker;

import com.taskforge.common.model.JobType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record WorkerRegistrationRequest(
        @NotBlank @Size(max = 100) String workerId,
        @NotBlank @Size(max = 255) String hostname,
        @Min(1) @Max(500) int concurrencyLimit,
        @Min(0) int activeExecutions,
        @NotNull @NotEmpty List<JobType> supportedJobTypes) { }
