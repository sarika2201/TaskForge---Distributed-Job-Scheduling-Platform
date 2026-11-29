package com.taskforge.controlplane.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.taskforge.common.model.UserRole;
import com.taskforge.controlplane.dto.auth.LoginRequest;
import com.taskforge.controlplane.dto.auth.RefreshRequest;
import com.taskforge.controlplane.dto.auth.RegisterRequest;
import com.taskforge.controlplane.entity.AuthSession;
import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.repository.AuthSessionRepository;
import com.taskforge.controlplane.repository.UserRepository;
import com.taskforge.controlplane.security.AuthenticatedUser;
import com.taskforge.controlplane.security.jwt.JwtTokenService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock UserRepository users;
    @Mock AuthSessionRepository sessions;
    @Mock PasswordEncoder passwords;
    @Mock JwtTokenService tokens;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        when(passwords.encode(anyString())).thenReturn("bcrypt-hash");
        lenient().when(tokens.issue(any(), any(), any())).thenReturn("signed-access-token");
        lenient().when(tokens.getAccessTokenSeconds()).thenReturn(900L);
        authService = new AuthService(users, sessions, passwords, tokens, 30);
    }

    @Test
    void registersWithHashedPasswordAndStandardUserRole() {
        when(users.existsByUsername("alice")).thenReturn(false);
        when(users.existsByEmail("alice@example.test")).thenReturn(false);
        when(users.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(UUID.randomUUID());
            user.setCreatedAt(Instant.now());
            return user;
        });
        when(sessions.save(any(AuthSession.class))).thenAnswer(invocation -> {
            AuthSession session = invocation.getArgument(0);
            session.setId(UUID.randomUUID());
            return session;
        });

        var response = authService.register(new RegisterRequest("Alice", "Alice@Example.test", "a-very-long-password"));
        ArgumentCaptor<User> savedUser = ArgumentCaptor.forClass(User.class);
        verify(users).save(savedUser.capture());

        assertThat(savedUser.getValue().getPasswordHash()).isEqualTo("bcrypt-hash");
        assertThat(savedUser.getValue().getPasswordHash()).isNotEqualTo("a-very-long-password");
        assertThat(savedUser.getValue().getRole()).isEqualTo(UserRole.USER);
        assertThat(savedUser.getValue().getUsername()).isEqualTo("alice");
        assertThat(response.accessToken()).isEqualTo("signed-access-token");
        assertThat(response.refreshToken()).hasSize(43);
        assertThat(response.user()).doesNotHaveToString("passwordHash");
    }

    @Test
    void loginUsesGenericFailureForUnknownAccount() {
        when(users.findByUsername("missing")).thenReturn(Optional.empty());
        when(passwords.matches("any-password", "bcrypt-hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("missing", "any-password")))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid username/email or password");
    }

    @Test
    void refreshRotatesTheStoredRefreshTokenDigest() {
        User user = User.builder().id(UUID.randomUUID()).username("alice").email("alice@example.test")
                .passwordHash("bcrypt-hash").role(UserRole.USER).enabled(true).createdAt(Instant.now()).build();
        AuthSession session = new AuthSession(user, "old-digest", Instant.now().plusSeconds(3600));
        session.setId(UUID.randomUUID());
        when(sessions.findRefreshSessionForUpdate(anyString(), any())).thenReturn(Optional.of(session));

        var response = authService.refresh(new RefreshRequest("old-refresh-token"));

        assertThat(response.refreshToken()).isNotEqualTo("old-refresh-token");
        assertThat(session.getRefreshTokenHash()).hasSize(64).isNotEqualTo("old-digest");
        verify(sessions).save(session);
    }

    @Test
    void logoutRevokesCurrentSession() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User user = User.builder().id(userId).username("alice").email("alice@example.test")
                .passwordHash("hash").role(UserRole.USER).enabled(true).build();
        AuthSession session = new AuthSession(user, "digest", Instant.now().plusSeconds(3600));
        when(sessions.findByIdAndUserIdAndRevokedAtIsNull(sessionId, userId)).thenReturn(Optional.of(session));

        authService.logout(new AuthenticatedUser(userId, sessionId, "alice", "alice@example.test", UserRole.USER, Instant.now()));

        assertThat(session.getRevokedAt()).isNotNull();
    }
}
