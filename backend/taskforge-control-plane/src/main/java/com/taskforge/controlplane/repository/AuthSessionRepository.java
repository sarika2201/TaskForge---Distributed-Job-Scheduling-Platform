package com.taskforge.controlplane.repository;

import com.taskforge.controlplane.entity.AuthSession;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AuthSession s where s.refreshTokenHash = :hash "
            + "and s.revokedAt is null and s.expiresAt > :now")
    Optional<AuthSession> findRefreshSessionForUpdate(@Param("hash") String hash, @Param("now") Instant now);

    Optional<AuthSession> findByIdAndUserIdAndRevokedAtIsNull(UUID id, UUID userId);

    @Query("select s from AuthSession s join fetch s.user u where s.id = :id "
            + "and s.revokedAt is null and s.expiresAt > :now and u.enabled = true")
    Optional<AuthSession> findActiveSessionWithUser(@Param("id") UUID id, @Param("now") Instant now);
}
