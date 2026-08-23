package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.NewPasswordSameAsCurrentException;
import com.udesax.identity_service.exception.PasswordResetTokenExpiredException;
import com.udesax.identity_service.exception.PasswordResetTokenNotFoundException;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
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
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final PasswordResetEmailSender passwordResetEmailSender;

    public void requestPasswordReset(String identifier) {
        String normalized = identifier.toLowerCase();
        Optional<User> maybeUser = userRepository.findByEmail(normalized)
                .or(() -> userRepository.findByUsernameNormalized(normalized));

        if (maybeUser.isEmpty()) {
            return;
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
            return;
        }

        user.setPasswordResetRequestCount(user.getPasswordResetRequestCount() + 1);
        user.setPasswordResetToken(UUID.randomUUID().toString());
        user.setPasswordResetTokenExpiresAt(now.plus(TOKEN_VALIDITY));

        userRepository.save(user);
        passwordResetEmailSender.sendResetLink(user.getEmail(), user.getPasswordResetToken());
    }

    public void resetPassword(String token, String newPassword) {
        User user = userRepository.findByPasswordResetToken(token)
                .orElseThrow(PasswordResetTokenNotFoundException::new);

        if (user.getPasswordResetTokenExpiresAt().isBefore(Instant.now())) {
            throw new PasswordResetTokenExpiredException();
        }

        PasswordPolicy.validate(newPassword);

        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new NewPasswordSameAsCurrentException();
        }

        refreshTokenService.revokeAllForUser(user.getId());

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setPasswordResetToken(null);
        user.setPasswordResetTokenExpiresAt(null);
        userRepository.save(user);
    }
}
