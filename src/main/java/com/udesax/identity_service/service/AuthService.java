package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AuthSession;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.AccountUnderReviewException;
import com.udesax.identity_service.exception.AdminAccessRequiredException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import com.udesax.identity_service.exception.NewPasswordSameAsCurrentException;
import com.udesax.identity_service.exception.PasswordAlreadyChangedException;
import com.udesax.identity_service.exception.PasswordChangeRequiredException;
import com.udesax.identity_service.exception.PasswordConfirmationMismatchException;
import com.udesax.identity_service.exception.TemporaryPasswordExpiredException;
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
public class AuthService {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private static final int ADMIN_MAX_ATTEMPTS = 3;
    private static final Duration ADMIN_LOCK_DURATION = Duration.ofMinutes(30);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final AuthSessionService authSessionService;
    private final AccessTokenValidationService accessTokenValidationService;

    @Transactional(
            noRollbackFor = {
                InvalidCredentialsException.class,
                PasswordChangeRequiredException.class,
                TemporaryPasswordExpiredException.class
            })
    public TokenPair login(String identifier, String rawPassword) {
        // 1. buscar usuario (email o username); no existe o eliminada -> genérico
        User user = lockedLoginCandidate(identifier);

        // 2. ¿bloqueada? -> rechazo inmediato sin chequear password
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
            throw new AccountLockedException(user.getLockedUntil());
        }

        // 3. ¿password incorrecta? -> incrementar/bloquear y genérico
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            registerFailedAttempt(user);
            throw new InvalidCredentialsException();
        }

        // 4. suspendida -> mensaje específico, sólo tras password correcta
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            throw new AccountSuspendedException();
        }
        if (user.getStatus() == AccountStatus.UNDER_REVIEW) {
            throw new AccountUnderReviewException();
        }

        // 5. email no verificado
        if (!user.isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }

        // 6. contraseña temporal de admin pendiente: no se emiten tokens (#50)
        requireNoPendingPasswordChange(user);

        // 7. éxito: resetear contador/lock y emitir tokens
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        return startSession(user);
    }

    @Transactional(
            noRollbackFor = {
                InvalidCredentialsException.class,
                AdminAccessRequiredException.class,
                AccountLockedException.class,
                PasswordChangeRequiredException.class,
                TemporaryPasswordExpiredException.class
            })
    public TokenPair adminLogin(String identifier, String rawPassword) {
        User user = verifyAdminCredentials(identifier, rawPassword);
        requireNoPendingPasswordChange(user);
        return startSession(user);
    }

    /**
     * Cambio obligatorio de la contraseña temporal (#50, CA.1). Es anónimo y
     * comparte el bloqueo del login administrativo: la temporal es una
     * credencial más y no puede probarse por fuerza bruta por esta vía.
     */
    @Transactional(
            noRollbackFor = {
                InvalidCredentialsException.class,
                AdminAccessRequiredException.class,
                AccountLockedException.class,
                PasswordAlreadyChangedException.class,
                TemporaryPasswordExpiredException.class,
                InvalidPasswordException.class,
                PasswordConfirmationMismatchException.class,
                NewPasswordSameAsCurrentException.class
            })
    public TokenPair changeTemporaryPassword(
            String identifier, String temporaryPassword, String newPassword, String confirmNewPassword) {
        User user = verifyAdminCredentials(identifier, temporaryPassword);
        if (!user.isMustChangePassword()) {
            throw new PasswordAlreadyChangedException();
        }
        if (isTemporaryPasswordExpired(user)) {
            throw new TemporaryPasswordExpiredException();
        }
        PasswordPolicy.validate(newPassword);
        if (!newPassword.equals(confirmNewPassword)) {
            throw new PasswordConfirmationMismatchException();
        }
        if (newPassword.equals(temporaryPassword)) {
            throw new NewPasswordSameAsCurrentException();
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        user.setTemporaryPasswordExpiresAt(null);
        return startSession(user);
    }

    /**
     * Lockout, contraseña, rol y estado del login administrativo. Devuelve el
     * usuario bloqueado para escritura y con el contador admin ya reseteado.
     */
    private User verifyAdminCredentials(String identifier, String rawPassword) {
        User user = lockedLoginCandidate(identifier);

        if (user.getAdminLockedUntil() != null && user.getAdminLockedUntil().isAfter(Instant.now())) {
            throw new AccountLockedException(user.getAdminLockedUntil());
        }

        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            // CA.3 exige que el formulario se bloquee EN el 3er fallo: si este
            // intento acaba de gatillar el lockout, se responde 423 de una,
            // no el 401 genérico (que recién avisaría en el siguiente intento).
            if (registerFailedAdminAttempt(user)) {
                throw new AccountLockedException(user.getAdminLockedUntil());
            }
            throw new InvalidCredentialsException();
        }

        // password correcta: ya no es un intento de fuerza bruta, se resetea el contador admin
        user.setAdminFailedLoginAttempts(0);
        user.setAdminLockedUntil(null);
        userRepository.save(user);

        if (user.getRole() == Role.USER) {
            throw new AdminAccessRequiredException();
        }

        if (user.getStatus() == AccountStatus.SUSPENDED) {
            throw new AccountSuspendedException();
        }
        if (user.getStatus() == AccountStatus.UNDER_REVIEW) {
            throw new AccountUnderReviewException();
        }
        return user;
    }

    /**
     * Con una contraseña temporal pendiente no se emiten tokens por ningún
     * login (#50, D4): ni el administrativo ni el de la app.
     */
    private void requireNoPendingPasswordChange(User user) {
        if (!user.isMustChangePassword()) {
            return;
        }
        if (isTemporaryPasswordExpired(user)) {
            throw new TemporaryPasswordExpiredException();
        }
        throw new PasswordChangeRequiredException();
    }

    private boolean isTemporaryPasswordExpired(User user) {
        Instant expiresAt = user.getTemporaryPasswordExpiresAt();
        return expiresAt == null || !expiresAt.isAfter(Instant.now());
    }

    @Transactional
    public TokenPair refresh(String rawRefreshToken) {
        // La primera lectura permite respetar el orden global de locks: user -> token -> session.
        RefreshTokenContext candidate = refreshTokenService.inspect(rawRefreshToken);

        User user = userRepository.findByIdForUpdate(candidate.userId()).orElseThrow(InvalidRefreshTokenException::new);

        // 3. re-chequear estado: una cuenta eliminada responde igual que un refresh
        // revocado (el borrado ya los revoca), sin revelar que la cuenta existió;
        // un suspendido no puede seguir refrescando
        if (user.getStatus() == AccountStatus.DELETED) {
            throw new InvalidRefreshTokenException();
        }
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            throw new AccountSuspendedException();
        }
        if (user.getStatus() == AccountStatus.UNDER_REVIEW) {
            throw new AccountUnderReviewException();
        }

        RefreshTokenContext consumed = refreshTokenService.consume(rawRefreshToken);
        if (!candidate.equals(consumed)) {
            throw new InvalidRefreshTokenException();
        }
        try {
            authSessionService.requireActive(consumed.sessionId(), consumed.userId());
        } catch (InvalidAccessTokenException exception) {
            throw new InvalidRefreshTokenException();
        }
        return issueTokens(user, consumed.sessionId());
    }

    @Transactional
    public void logout(String rawAccessToken) {
        AuthenticatedSession authenticated = accessTokenValidationService.validateForUpdate(rawAccessToken);
        authSessionService.revokeSession(authenticated.sid(), authenticated.sub());
        refreshTokenService.revokeAllForSession(authenticated.sid());
    }

    public AuthenticatedSession validate(String rawAccessToken) {
        return accessTokenValidationService.validate(rawAccessToken);
    }

    /**
     * Usuario del login (app o admin) bloqueado para escritura. Una cuenta
     * eliminada se trata igual que una inexistente: 401 genérico antes de mirar
     * lockout o contraseña, sin contar intentos ni revelar que la cuenta existió.
     */
    private User lockedLoginCandidate(String identifier) {
        User candidate = findByIdentifier(identifier).orElseThrow(InvalidCredentialsException::new);
        User user = userRepository.findByIdForUpdate(candidate.getId()).orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() == AccountStatus.DELETED) {
            throw new InvalidCredentialsException();
        }
        return user;
    }

    private Optional<User> findByIdentifier(String identifier) {
        return userRepository
                .findByEmail(UserIdentifier.normalizeEmail(identifier))
                .or(() -> userRepository.findByUsernameNormalized(UserIdentifier.normalizeUsername(identifier)));
    }

    private void registerFailedAttempt(User user) {
        user.setFailedLoginAttempts(user.getFailedLoginAttempts() + 1);
        if (user.getFailedLoginAttempts() >= MAX_ATTEMPTS) {
            user.setLockedUntil(Instant.now().plus(LOCK_DURATION));
            user.setFailedLoginAttempts(0);
        }
        userRepository.save(user);
    }

    /** @return true si este intento acaba de gatillar el bloqueo de la cuenta. */
    private boolean registerFailedAdminAttempt(User user) {
        user.setAdminFailedLoginAttempts(user.getAdminFailedLoginAttempts() + 1);
        boolean justLocked = user.getAdminFailedLoginAttempts() >= ADMIN_MAX_ATTEMPTS;
        if (justLocked) {
            user.setAdminLockedUntil(Instant.now().plus(ADMIN_LOCK_DURATION));
            user.setAdminFailedLoginAttempts(0);
        }
        userRepository.save(user);
        return justLocked;
    }

    /**
     * Inicio de sesión exitoso (app, Backoffice o cambio de la temporal): registra
     * la última conexión (#172) y abre una sesión nueva. El refresh no pasa por acá.
     */
    private TokenPair startSession(User user) {
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);
        AuthSession session = authSessionService.create(user);
        return issueTokens(user, session.getId());
    }

    private TokenPair issueTokens(User user, UUID sessionId) {
        String accessToken = jwtService.generateAccessToken(user, sessionId);
        String refreshToken = refreshTokenService.issue(user, sessionId);
        return new TokenPair(accessToken, refreshToken);
    }
}
