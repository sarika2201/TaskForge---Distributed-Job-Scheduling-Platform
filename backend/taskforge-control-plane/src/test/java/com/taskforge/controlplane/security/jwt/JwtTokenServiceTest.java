package com.taskforge.controlplane.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.UserRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtTokenServiceTest {
    private final JwtTokenService tokenService = new JwtTokenService(
            "0123456789abcdef0123456789abcdef", 900, "taskforge-test", new ObjectMapper());

    @Test
    void issuesAndValidatesSignedAccessTokenClaims() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        var claims = tokenService.validate(tokenService.issue(userId, UserRole.USER, sessionId));

        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(claims.sessionId()).isEqualTo(sessionId);
        assertThat(claims.role()).isEqualTo(UserRole.USER);
        assertThat(claims.expiresAt()).isAfter(java.time.Instant.now());
    }

    @Test
    void rejectsTamperedToken() {
        String token = tokenService.issue(UUID.randomUUID(), UserRole.USER, UUID.randomUUID());
        String[] parts = token.split("\\.");
        parts[1] = parts[1].substring(0, parts[1].length() - 1) + (parts[1].endsWith("a") ? "b" : "a");

        assertThatThrownBy(() -> tokenService.validate(String.join(".", parts)))
                .isInstanceOf(InvalidAccessTokenException.class);
    }

    @Test
    void requiresStrongSigningSecret() {
        assertThatThrownBy(() -> new JwtTokenService("too-short", 900, "taskforge-test", new ObjectMapper()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
