package com.taskforge.controlplane.service.kafka;

import java.util.UUID;

public record OutboxClaim(UUID id, UUID token, String topic, String key, String payload, int retryCount) { }
