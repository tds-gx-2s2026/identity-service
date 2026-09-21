package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AuthSession;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.AdminAccessRequiredException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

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

    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public TokenPair login(String identifier, String rawPassword) {
        // 1. buscar usuario (email o username); no existe -> genérico
        User candidate = findByIdentifier(identifier)
                .orElseThrow(InvalidCredentialsException::new);
        User user = userRepository.findByIdForUpdate(candidate.getId())
                .orElseThrow(InvalidCredentialsException::new);

        // 2. ¿bloqueada? -> rechazo inmediato sin chequear password
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
            throw new AccountLockedException(user.getLockedUntil());
        }

        // 3. ¿password incorrecta? -> incrementar/bloquear y genérico
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            registerFailedAttempt(user);
            throw new InvalidCredentialsException();
        }

        // 4. suspendida/eliminada -> mensaje específico, sólo tras password correcta
        if (user.getStatus() == AccountStatus.SUSPENDED
                || user.getStatus() == AccountStatus.DELETED) {
            throw new AccountSuspendedException();
        }

        // 5. email no verificado
        if (!user.isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }

        // 6. éxito: resetear contador/lock y emitir tokens
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);

        AuthSession session = authSessionService.create(user);
        return issueTokens(user, session.getId());
    }

    @Transactional(noRollbackFor = {InvalidCredentialsException.class, AdminAccessRequiredException.class,
            AccountLockedException.class})
    public TokenPair adminLogin(String identifier, String rawPassword) {
        User candidate = findByIdentifier(identifier)
                .orElseThrow(InvalidCredentialsException::new);
        User user = userRepository.findByIdForUpdate(candidate.getId())
                .orElseThrow(InvalidCredentialsException::new);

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

        if (user.getStatus() == AccountStatus.SUSPENDED
                || user.getStatus() == AccountStatus.DELETED) {
            throw new AccountSuspendedException();
        }

        AuthSession session = authSessionService.create(user);
        return issueTokens(user, session.getId());
    }

    @Transactional
    public TokenPair refresh(String rawRefreshToken) {
        // La primera lectura permite respetar el orden global de locks: user -> token -> session.
        RefreshTokenContext candidate = refreshTokenService.inspect(rawRefreshToken);

        User user = userRepository.findByIdForUpdate(candidate.userId())
                .orElseThrow(InvalidRefreshTokenException::new);

        // 3. re-chequear estado: un suspendido no puede seguir refrescando
        if (user.getStatus() == AccountStatus.SUSPENDED
                || user.getStatus() == AccountStatus.DELETED) {
            throw new AccountSuspendedException();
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

    private Optional<User> findByIdentifier(String identifier) {
        String normalized = identifier.toLowerCase();
        return userRepository.findByEmail(normalized)
                .or(() -> userRepository.findByUsernameNormalized(normalized));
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

    private TokenPair issueTokens(User user, UUID sessionId) {
        String accessToken = jwtService.generateAccessToken(user, sessionId);
        String refreshToken = refreshTokenService.issue(user, sessionId);
        return new TokenPair(accessToken, refreshToken);
    }
}
