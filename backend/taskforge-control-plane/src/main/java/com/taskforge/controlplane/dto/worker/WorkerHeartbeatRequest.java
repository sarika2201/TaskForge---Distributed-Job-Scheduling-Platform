package com.taskforge.controlplane.dto.worker;

import jakarta.validation.constraints.Min;

public record WorkerHeartbeatRequest(@Min(0) int activeExecutions) { }
