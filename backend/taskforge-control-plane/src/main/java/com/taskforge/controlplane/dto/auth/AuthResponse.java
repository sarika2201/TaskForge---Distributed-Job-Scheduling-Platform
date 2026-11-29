package com.taskforge.controlplane.dto.auth;

public record AuthResponse(String accessToken, String refreshToken, String tokenType,
                           long expiresIn, UserProfileResponse user) { }
