package com.udesax.identity_service.repository;

import com.udesax.identity_service.entity.EmailVerificationToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.List;
import java.util.UUID;
import com.udesax.identity_service.entity.User;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, UUID> {
    Optional<EmailVerificationToken> findByToken(String token);

    List<EmailVerificationToken> findAllByUserAndUsedFalse(User user);
}
