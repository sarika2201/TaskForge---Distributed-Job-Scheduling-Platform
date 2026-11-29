package com.taskforge.controlplane.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.UserRole;
import com.taskforge.controlplane.config.SecurityConfig;
import com.taskforge.controlplane.dto.auth.AuthResponse;
import com.taskforge.controlplane.dto.auth.UserProfileResponse;
import com.taskforge.controlplane.exception.AuthExceptionHandler;
import com.taskforge.controlplane.security.AuthenticatedUser;
import com.taskforge.controlplane.security.SecurityErrorHandlers;
import com.taskforge.controlplane.security.jwt.JwtAuthenticationFilter;
import com.taskforge.controlplane.service.auth.AuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, SecurityErrorHandlers.class, AuthExceptionHandler.class})
class AuthControllerTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean AuthService authService;
    @MockitoBean JwtAuthenticationFilter jwtAuthenticationFilter;

    private final UUID userId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final UserProfileResponse profile = new UserProfileResponse(
            userId, "alice", "alice@example.test", UserRole.USER, Instant.parse("2026-01-01T00:00:00Z"));
    private final AuthResponse tokens = new AuthResponse("access-token", "refresh-token", "Bearer", 900, profile);

    @BeforeEach
    void passThroughJwtFilter() throws Exception {
        doAnswer(invocation -> {
            ((FilterChain) invocation.getArgument(2)).doFilter(
                    (ServletRequest) invocation.getArgument(0), (ServletResponse) invocation.getArgument(1));
            return null;
        }).when(jwtAuthenticationFilter).doFilter(any(), any(), any());
    }

    @Test
    void registrationReturnsTokensAndNeverReturnsPasswordHash() throws Exception {
        when(authService.register(any())).thenReturn(tokens);
        mockMvc.perform(post("/api/v1/auth/register").contentType("application/json")
                        .content(json(Map.of("username", "alice", "email", "alice@example.test", "password", "a-very-long-password"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").value("access-token"))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());
    }

    @Test
    void registrationValidatesPayloadBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType("application/json")
                        .content(json(Map.of("username", "a", "email", "not-an-email", "password", "short"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        verify(authService, never()).register(any());
    }

    @Test
    void loginAndRefreshReturnTokenPairs() throws Exception {
        when(authService.login(any())).thenReturn(tokens);
        when(authService.refresh(any())).thenReturn(tokens);
        mockMvc.perform(post("/api/v1/auth/login").contentType("application/json")
                        .content(json(Map.of("identifier", "alice", "password", "a-very-long-password"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"));
        mockMvc.perform(post("/api/v1/auth/refresh").contentType("application/json")
                        .content(json(Map.of("refreshToken", "refresh-token"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.refreshToken").value("refresh-token"));
    }

    @Test
    void profileAndLogoutRequireAndUseCurrentPrincipal() throws Exception {
        AuthenticatedUser user = new AuthenticatedUser(userId, sessionId, "alice", "alice@example.test",
                UserRole.USER, profile.createdAt());
        var auth = new UsernamePasswordAuthenticationToken(user, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
        when(authService.profile(user)).thenReturn(profile);

        mockMvc.perform(get("/api/v1/auth/me").with(authentication(auth)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("alice@example.test"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mockMvc.perform(post("/api/v1/auth/logout").with(authentication(auth)))
                .andExpect(status().isNoContent());
        verify(authService).logout(user);
    }

    @Test
    void standardUserCannotAccessAdminOrUserManagementRoutes() throws Exception {
        var member = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("alice").roles("USER");
        mockMvc.perform(get("/api/v1/admin/check").with(member))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));
        mockMvc.perform(get("/api/v1/users").with(member))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));
    }

    private String json(Map<String, String> payload) throws Exception {
        return objectMapper.writeValueAsString(payload);
    }
}
