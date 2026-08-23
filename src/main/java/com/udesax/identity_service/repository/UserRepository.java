package com.udesax.identity_service.repository;

import com.udesax.identity_service.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByUsernameNormalized(String usernameNormalized);

    boolean existsByUsernameNormalizedAndIdNot(String usernameNormalized, UUID id);

    Optional<User> findByUsernameNormalized(String usernameNormalized);

    Optional<User> findByPasswordResetToken(String passwordResetToken);
}
