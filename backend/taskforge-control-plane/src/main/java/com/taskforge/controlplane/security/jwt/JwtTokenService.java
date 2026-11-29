package com.taskforge.controlplane.security.jwt;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.common.model.UserRole;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Issues and validates short-lived HS256 access tokens. */
@Service
public class JwtTokenService {
    private static final String ALGORITHM = "HmacSHA256";
    private static final String HEADER = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] secret;
    private final long accessTokenSeconds;
    private final String issuer;
    private final ObjectMapper objectMapper;

    public JwtTokenService(
            @Value("${taskforge.auth.jwt-secret}") String secret,
            @Value("${taskforge.auth.access-token-seconds:900}") long accessTokenSeconds,
            @Value("${taskforge.auth.issuer:taskforge}") String issuer,
            ObjectMapper objectMapper) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        if (this.secret.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 bytes");
        }
        if (accessTokenSeconds < 60 || accessTokenSeconds > 3600) {
            throw new IllegalArgumentException("Access-token lifetime must be between 60 and 3600 seconds");
        }
        this.accessTokenSeconds = accessTokenSeconds;
        this.issuer = issuer;
        this.objectMapper = objectMapper;
    }

    public String issue(UUID userId, UserRole role, UUID sessionId) {
        Instant now = Instant.now();
        Map<String, Object> claims = Map.of(
                "iss", issuer,
                "sub", userId.toString(),
                "sid", sessionId.toString(),
                "role", role.name(),
                "iat", now.getEpochSecond(),
                "exp", now.plusSeconds(accessTokenSeconds).getEpochSecond());
        try {
            String payload = ENCODER.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = HEADER + "." + payload;
            return signingInput + "." + ENCODER.encodeToString(sign(signingInput));
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to issue access token", exception);
        }
    }

    public AccessClaims validate(String token) {
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 3 || !HEADER.equals(parts[0])) {
                throw new InvalidAccessTokenException();
            }
            String signingInput = parts[0] + "." + parts[1];
            byte[] suppliedSignature = DECODER.decode(parts[2]);
            if (!MessageDigest.isEqual(sign(signingInput), suppliedSignature)) {
                throw new InvalidAccessTokenException();
            }
            Map<String, Object> claims = objectMapper.readValue(DECODER.decode(parts[1]), new TypeReference<>() { });
            long issuedAt = ((Number) claims.get("iat")).longValue();
            long expiresAt = ((Number) claims.get("exp")).longValue();
            long now = Instant.now().getEpochSecond();
            if (!issuer.equals(claims.get("iss")) || expiresAt <= now || issuedAt > now + 60
                    || expiresAt <= issuedAt || expiresAt - issuedAt > 3600) {
                throw new InvalidAccessTokenException();
            }
            UUID userId = UUID.fromString((String) claims.get("sub"));
            UUID sessionId = UUID.fromString((String) claims.get("sid"));
            UserRole role = UserRole.valueOf((String) claims.get("role"));
            return new AccessClaims(userId, sessionId, role, Instant.ofEpochSecond(expiresAt));
        } catch (InvalidAccessTokenException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new InvalidAccessTokenException(exception);
        }
    }

    private byte[] sign(String value) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(ALGORITHM);
        mac.init(new SecretKeySpec(secret, ALGORITHM));
        return mac.doFinal(value.getBytes(StandardCharsets.US_ASCII));
    }

    public long getAccessTokenSeconds() { return accessTokenSeconds; }

    public record AccessClaims(UUID userId, UUID sessionId, UserRole role, Instant expiresAt) { }
}
