package com.taskforge.controlplane.dto.auth;

import com.taskforge.common.model.UserRole;
import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(UUID id, String username, String email, UserRole role, Instant createdAt) { }
