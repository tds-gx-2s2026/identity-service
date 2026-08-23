package com.udesax.identity_service.repository;

import com.udesax.identity_service.entity.RefreshToken;
import com.udesax.identity_service.service.RefreshTokenContext;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;
import java.util.List;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Query("select new com.udesax.identity_service.service.RefreshTokenContext("
            + "token.userId, token.sessionId) from RefreshToken token "
            + "where token.tokenHash = :tokenHash and token.revoked = false "
            + "and token.expiresAt > CURRENT_TIMESTAMP")
    Optional<RefreshTokenContext> findUsableContextByTokenHash(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select token from RefreshToken token where token.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    List<RefreshToken> findAllByUserIdAndRevokedFalse(UUID userId);

    List<RefreshToken> findAllBySessionIdAndRevokedFalse(UUID sessionId);
}
