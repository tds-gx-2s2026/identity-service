package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AuthSession;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.repository.AuthSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthSessionService {

    private final AuthSessionRepository repository;

    public AuthSession create(User user) {
        AuthSession session = new AuthSession();
        session.setId(UUID.randomUUID());
        session.setUserId(user.getId());
        return repository.save(session);
    }

    public AuthSession requireActive(UUID sessionId, UUID userId) {
        return requireOwnedAndActive(repository.findById(sessionId).orElse(null), userId);
    }

    public AuthSession requireActiveForUpdate(UUID sessionId, UUID userId) {
        return requireOwnedAndActive(repository.findByIdForUpdate(sessionId).orElse(null), userId);
    }

    public void revokeSession(UUID sessionId, UUID userId) {
        AuthSession session = requireActiveForUpdate(sessionId, userId);
        session.revoke(Instant.now());
        repository.save(session);
    }

    public void revokeAllForUser(UUID userId) {
        List<AuthSession> activeSessions = repository.findAllByUserIdAndRevokedAtIsNull(userId);
        Instant revokedAt = Instant.now();
        activeSessions.forEach(session -> session.revoke(revokedAt));
        repository.saveAll(activeSessions);
    }

    private AuthSession requireOwnedAndActive(AuthSession session, UUID userId) {
        if (session == null
                || !session.getUserId().equals(userId)
                || session.getRevokedAt() != null) {
            throw new InvalidAccessTokenException();
        }
        return session;
    }
}
