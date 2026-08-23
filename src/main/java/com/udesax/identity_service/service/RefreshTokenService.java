package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.RefreshToken;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.List;

@Service
public class RefreshTokenService {

    private final RefreshTokenRepository repository;
    private final long refreshTokenExpirationMs;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(
            RefreshTokenRepository repository,
            @Value("${jwt.refresh-token-expiration}") long refreshTokenExpirationMs) {
        this.repository = repository;
        this.refreshTokenExpirationMs = refreshTokenExpirationMs;
    }

    public String issue(User user, UUID sessionId) {
        String raw = generateRawToken();
        RefreshToken token = new RefreshToken();
        token.setUserId(user.getId());
        token.setSessionId(sessionId);
        token.setTokenHash(hash(raw));
        token.setExpiresAt(Instant.now().plusMillis(refreshTokenExpirationMs));
        token.setRevoked(false);
        repository.save(token);
        return raw;
    }

    public RefreshTokenContext inspect(String rawToken) {
        return repository.findUsableContextByTokenHash(hash(rawToken))
                .orElseThrow(InvalidRefreshTokenException::new);
    }

    public RefreshTokenContext consume(String rawToken) {
        RefreshToken token = repository.findByTokenHashForUpdate(hash(rawToken))
                .orElseThrow(InvalidRefreshTokenException::new);
        requireUsable(token);
        token.setRevoked(true);
        repository.save(token);
        return contextOf(token);
    }

    public void revoke(String rawToken) {
        repository.findByTokenHash(hash(rawToken)).ifPresent(token -> {
            token.setRevoked(true);
            repository.save(token);
        });
    }

    public void revokeAllForUser(UUID userId) {
        List<RefreshToken> activeTokens = repository.findAllByUserIdAndRevokedFalse(userId);
        activeTokens.forEach(token -> token.setRevoked(true));
        repository.saveAll(activeTokens);
    }

    public void revokeAllForSession(UUID sessionId) {
        List<RefreshToken> activeTokens = repository.findAllBySessionIdAndRevokedFalse(sessionId);
        activeTokens.forEach(token -> token.setRevoked(true));
        repository.saveAll(activeTokens);
    }

    private void requireUsable(RefreshToken token) {
        if (token.isRevoked() || !token.getExpiresAt().isAfter(Instant.now())) {
            throw new InvalidRefreshTokenException();
        }
    }

    private RefreshTokenContext contextOf(RefreshToken token) {
        if (token.getUserId() == null || token.getSessionId() == null) {
            throw new InvalidRefreshTokenException();
        }
        return new RefreshTokenContext(token.getUserId(), token.getSessionId());
    }

    private String generateRawToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }

    }
}
