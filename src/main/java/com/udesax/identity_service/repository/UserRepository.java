package com.udesax.identity_service.repository;

import com.udesax.identity_service.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByUsernameNormalized(String usernameNormalized);

    boolean existsByUsernameNormalizedAndIdNot(String usernameNormalized, UUID id);

    Optional<User> findByUsernameNormalized(String usernameNormalized);

    Optional<User> findByPasswordResetToken(String passwordResetToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from User user where user.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from User user where user.passwordResetToken = :token")
    Optional<User> findByPasswordResetTokenForUpdate(@Param("token") String token);
}
