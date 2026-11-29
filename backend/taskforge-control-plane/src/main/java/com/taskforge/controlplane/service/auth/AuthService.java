package com.taskforge.controlplane.service.auth;

import com.taskforge.common.model.UserRole;
import com.taskforge.controlplane.dto.auth.AuthResponse;
import com.taskforge.controlplane.dto.auth.LoginRequest;
import com.taskforge.controlplane.dto.auth.RefreshRequest;
import com.taskforge.controlplane.dto.auth.RegisterRequest;
import com.taskforge.controlplane.dto.auth.UserProfileResponse;
import com.taskforge.controlplane.entity.AuthSession;
import com.taskforge.controlplane.entity.User;
import com.taskforge.controlplane.repository.AuthSessionRepository;
import com.taskforge.controlplane.repository.UserRepository;
import com.taskforge.controlplane.security.AuthenticatedUser;
import com.taskforge.controlplane.security.jwt.JwtTokenService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserRepository userRepository;
    private final AuthSessionRepository sessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService tokenService;
    private final long refreshTokenDays;
    private final String dummyPasswordHash;

    public AuthService(UserRepository userRepository, AuthSessionRepository sessionRepository,
            PasswordEncoder passwordEncoder, JwtTokenService tokenService,
            @Value("${taskforge.auth.refresh-token-days:30}") long refreshTokenDays) {
        if (refreshTokenDays < 1 || refreshTokenDays > 90) {
            throw new IllegalArgumentException("Refresh-token lifetime must be between 1 and 90 days");
        }
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokenDays = refreshTokenDays;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String username = request.username().trim().toLowerCase(Locale.ROOT);
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByUsername(username) || userRepository.existsByEmail(email)) {
            throw new AuthException("ACCOUNT_CONFLICT", 409, "An account with those details already exists");
        }
        User user = userRepository.save(User.builder()
                .username(username).email(email).passwordHash(passwordEncoder.encode(request.password()))
                .role(UserRole.USER).enabled(true).build());
        return createSession(user, Instant.now().plus(refreshTokenDays, ChronoUnit.DAYS));
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String identifier = request.identifier().trim().toLowerCase(Locale.ROOT);
        Optional<User> candidate = identifier.contains("@")
                ? userRepository.findByEmail(identifier) : userRepository.findByUsername(identifier);
        String hash = candidate.map(User::getPasswordHash).orElse(dummyPasswordHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        User user = candidate.filter(User::isEnabled).filter(ignored -> passwordMatches)
                .orElseThrow(() -> new AuthException("INVALID_CREDENTIALS", 401, "Invalid username/email or password"));
        return createSession(user, Instant.now().plus(refreshTokenDays, ChronoUnit.DAYS));
    }

    @Transactional(noRollbackFor = AuthException.class)
    public AuthResponse refresh(RefreshRequest request) {
        AuthSession session = sessionRepository.findRefreshSessionForUpdate(hashToken(request.refreshToken()), Instant.now())
                .orElseThrow(() -> new AuthException("INVALID_REFRESH_TOKEN", 401, "Refresh token is invalid or expired"));
        User user = session.getUser();
        if (!user.isEnabled()) {
            session.setRevokedAt(Instant.now());
            throw new AuthException("INVALID_REFRESH_TOKEN", 401, "Refresh token is invalid or expired");
        }
        String replacement = newRefreshToken();
        session.setRefreshTokenHash(hashToken(replacement));
        sessionRepository.save(session);
        return response(user, session.getId(), replacement);
    }

    @Transactional
    public void logout(AuthenticatedUser principal) {
        sessionRepository.findByIdAndUserIdAndRevokedAtIsNull(principal.sessionId(), principal.id())
                .ifPresent(session -> session.setRevokedAt(Instant.now()));
    }

    public UserProfileResponse profile(AuthenticatedUser user) {
        return new UserProfileResponse(user.id(), user.username(), user.email(), user.role(), user.createdAt());
    }

    private AuthResponse createSession(User user, Instant expiresAt) {
        String refreshToken = newRefreshToken();
        AuthSession session = sessionRepository.save(new AuthSession(user, hashToken(refreshToken), expiresAt));
        return response(user, session.getId(), refreshToken);
    }

    private AuthResponse response(User user, UUID sessionId, String refreshToken) {
        String accessToken = tokenService.issue(user.getId(), user.getRole(), sessionId);
        return new AuthResponse(accessToken, refreshToken, "Bearer", tokenService.getAccessTokenSeconds(),
                new UserProfileResponse(user.getId(), user.getUsername(), user.getEmail(), user.getRole(), user.getCreatedAt()));
    }

    private static String newRefreshToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hashToken(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}

