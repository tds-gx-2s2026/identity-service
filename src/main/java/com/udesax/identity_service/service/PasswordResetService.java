package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.NewPasswordSameAsCurrentException;
import com.udesax.identity_service.exception.PasswordResetTokenExpiredException;
import com.udesax.identity_service.exception.PasswordResetTokenNotFoundException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private static final Duration TOKEN_VALIDITY = Duration.ofMinutes(10);
    private static final int MAX_RESET_REQUESTS_PER_DAY = 3;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final AuthSessionService authSessionService;
    private final PasswordResetEmailSender passwordResetEmailSender;

    public void requestPasswordReset(String identifier) {
        Optional<User> maybeUser = userRepository
                .findByEmail(UserIdentifier.normalizeEmail(identifier))
                .or(() -> userRepository.findByUsernameNormalized(UserIdentifier.normalizeUsername(identifier)));

        // Inexistente o eliminada: misma respuesta y sin mail, no revela que la cuenta existió.
        if (maybeUser.isEmpty() || maybeUser.get().getStatus() == AccountStatus.DELETED) {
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

    /**
     * Valida el token sin consumirlo, para que la página web de reseteo (#234)
     * muestre el error antes de pedir la contraseña. Mismas reglas que
     * {@link #resetPassword}: inexistente, ya usado o de una cuenta eliminada
     * da "no encontrado"; fuera de los 10 minutos, "vencido".
     */
    @Transactional(readOnly = true)
    public void validateResetToken(String token) {
        User user = userRepository
                .findByPasswordResetToken(token)
                .filter(candidate -> candidate.getStatus() != AccountStatus.DELETED)
                .orElseThrow(PasswordResetTokenNotFoundException::new);

        if (user.getPasswordResetTokenExpiresAt().isBefore(Instant.now())) {
            throw new PasswordResetTokenExpiredException();
        }
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        User user = userRepository
                .findByPasswordResetTokenForUpdate(token)
                .filter(candidate -> candidate.getStatus() != AccountStatus.DELETED)
                .orElseThrow(PasswordResetTokenNotFoundException::new);

        if (user.getPasswordResetTokenExpiresAt().isBefore(Instant.now())) {
            throw new PasswordResetTokenExpiredException();
        }

        PasswordPolicy.validate(newPassword);

        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new NewPasswordSameAsCurrentException();
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setPasswordResetToken(null);
        user.setPasswordResetTokenExpiresAt(null);
        // Quien probó ser dueño del email y eligió su propia contraseña ya no
        // tiene una temporal pendiente (#50).
        user.setMustChangePassword(false);
        user.setTemporaryPasswordExpiresAt(null);
        userRepository.save(user);
        authSessionService.revokeAllForUser(user.getId());
        refreshTokenService.revokeAllForUser(user.getId());
    }
}
