package com.taskforge.controlplane.dto.worker;

import com.taskforge.common.model.WorkerStatus;
import jakarta.validation.constraints.NotNull;

public record WorkerStatusRequest(@NotNull WorkerStatus status) { }
