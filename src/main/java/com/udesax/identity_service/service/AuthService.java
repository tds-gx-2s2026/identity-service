package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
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
public class AuthService {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public TokenPair login(String identifier, String rawPassword) {
        // 1. buscar usuario (email o username); no existe -> genérico
        User user = findByIdentifier(identifier)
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

        return issueTokens(user);
    }

    public TokenPair refresh(String rawRefreshToken) {
        // 1. validar el refresh token -> userId (lanza si falta/expiró/revocado)
        UUID userId = refreshTokenService.validateAndGetUserId(rawRefreshToken);

        // 2. cargar el usuario (caso borde: no existe)
        User user = userRepository.findById(userId)
                .orElseThrow(InvalidRefreshTokenException::new);

        // 3. re-chequear estado: un suspendido no puede seguir refrescando
        if (user.getStatus() == AccountStatus.SUSPENDED
                || user.getStatus() == AccountStatus.DELETED) {
            throw new AccountSuspendedException();
        }

        // 4. rotación: revocar el viejo y 5. emitir un par nuevo
        refreshTokenService.revoke(rawRefreshToken);
        return issueTokens(user);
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

    private TokenPair issueTokens(User user) {
        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = refreshTokenService.issue(user);
        return new TokenPair(accessToken, refreshToken);
    }
}
