package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.TooManyPasswordResetRequestsException;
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
    private static final int MAX_RESET_REQUESTS_PER_DAY = 3;

    private final UserRepository userRepository;

    public void requestPasswordReset(String email) {
        Optional<User> maybeUser = userRepository.findByEmail(email.toLowerCase());

        if (maybeUser.isEmpty()) {
            return; // CA.4: no revelar si la cuenta existe o no
        }

        User user = maybeUser.get();
        Instant now = Instant.now();

        boolean windowExpired = user.getPasswordResetWindowStart() == null
                || Duration.between(user.getPasswordResetWindowStart(), now).toHours() >= 24;

        if (windowExpired) {
            user.setPasswordResetWindowStart(now);
            user.setPasswordResetRequestCount(0);
        }

        if (user.getPasswordResetRequestCount() >= MAX_RESET_REQUESTS_PER_DAY) {
            throw new TooManyPasswordResetRequestsException(email);
        }

        user.setPasswordResetRequestCount(user.getPasswordResetRequestCount() + 1);
        user.setPasswordResetToken(UUID.randomUUID().toString());
        user.setPasswordResetTokenExpiresAt(now.plus(TOKEN_VALIDITY));

        userRepository.save(user);
    }
}