package com.taskforge.controlplane.security;

import com.taskforge.common.model.UserRole;
import java.util.UUID;

public record AuthenticatedUser(UUID id, String username, String email, UserRole role) { }
