package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.ChangePasswordRequest;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.NewPasswordSameAsCurrentException;
import com.udesax.identity_service.exception.PasswordConfirmationMismatchException;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PasswordChangeService {
    private static final int MAX_CURRENT_PASSWORD_ATTEMPTS = 3;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserService userService;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final AuthSessionService authSessionService;
    private final SecurityNotificationSender notificationSender;

    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public void change(UUID userId, ChangePasswordRequest request) {
        User user = userService.activeUserForUpdate(userId);
        Instant now = Instant.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new AccountLockedException(user.getLockedUntil());
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            registerFailure(user, now);
            throw new InvalidCredentialsException();
        }
        if (!request.newPassword().equals(request.confirmNewPassword())) {
            throw new PasswordConfirmationMismatchException();
        }
        PasswordPolicy.validate(request.newPassword());
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new NewPasswordSameAsCurrentException();
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setFailedPasswordChangeAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);
        authSessionService.revokeAllForUser(userId);
        refreshTokenService.revokeAllForUser(userId);
        notificationSender.sendPasswordChanged(user.getEmail());
    }

    private void registerFailure(User user, Instant now) {
        int attempts = user.getFailedPasswordChangeAttempts() + 1;
        if (attempts >= MAX_CURRENT_PASSWORD_ATTEMPTS) {
            user.setFailedPasswordChangeAttempts(0);
            user.setLockedUntil(now.plus(LOCK_DURATION));
        } else {
            user.setFailedPasswordChangeAttempts(attempts);
        }
        userRepository.save(user);
    }
}
