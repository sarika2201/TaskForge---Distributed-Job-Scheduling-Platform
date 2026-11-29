package com.taskforge.controlplane.repository;

import com.taskforge.controlplane.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repository for User entity operations.
 *
 * findByUsername and findByEmail are used for authentication lookups.
 * existsByUsername/existsByEmail are used during registration to avoid duplicates without
 * loading the full entity — more efficient than Optional.isPresent().
 */
@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByUsername(String username);

    Optional<User> findByEmail(String email);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);
}
