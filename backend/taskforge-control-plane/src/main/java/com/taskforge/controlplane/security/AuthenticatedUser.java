package com.taskforge.controlplane.security;

import com.taskforge.common.model.UserRole;
import java.time.Instant;
import java.util.UUID;

public record AuthenticatedUser(UUID id, UUID sessionId, String username, String email,
                                UserRole role, Instant createdAt) { }
