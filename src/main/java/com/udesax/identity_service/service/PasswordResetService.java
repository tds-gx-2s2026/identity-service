package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private static final Duration TOKEN_VALIDITY = Duration.ofMinutes(10);

    private final UserRepository userRepository;

    public void requestPasswordReset(String email) {
        Optional<User> maybeUser = userRepository.findByEmail(email.toLowerCase());

        if (maybeUser.isEmpty()) {
            return; // CA.4: no revelar si la cuenta existe o no
        }

        User user = maybeUser.get();
        user.setPasswordResetToken(UUID.randomUUID().toString());
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(TOKEN_VALIDITY));

        userRepository.save(user);
    }
}