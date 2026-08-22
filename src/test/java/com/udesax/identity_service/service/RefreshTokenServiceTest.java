package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.RefreshToken;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    private static final long SEVEN_DAYS_MS = 604_800_000L;

    @Mock
    private RefreshTokenRepository repository;

    @Captor
    private ArgumentCaptor<RefreshToken> tokenCaptor;

    private User userWithId() {
        User user = new User();
        user.setId(UUID.randomUUID());
        return user;
    }

    @Test
    void issue_guardaHashYDevuelveTokenCrudo() {
        RefreshTokenService service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
        User user = userWithId();
        when(repository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

        String raw = service.issue(user);

        assertThat(raw).isNotBlank();
        verify(repository).save(tokenCaptor.capture());
        RefreshToken saved = tokenCaptor.getValue();
        assertThat(saved.getUserId()).isEqualTo(user.getId());
        assertThat(saved.getTokenHash()).isNotEqualTo(raw); // se guarda hasheado, no crudo
        assertThat(saved.isRevoked()).isFalse();
        assertThat(saved.getExpiresAt()).isAfter(Instant.now());
    }

    @Test
    void validate_tokenValido_devuelveUserId() {
        RefreshTokenService service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
        UUID userId = UUID.randomUUID();
        RefreshToken row = new RefreshToken();
        row.setUserId(userId);
        row.setExpiresAt(Instant.now().plus(1, ChronoUnit.DAYS));
        row.setRevoked(false);
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(row));

        assertThat(service.validateAndGetUserId("cualquier-cosa")).isEqualTo(userId);
    }

    @Test
    void validate_tokenInexistente_lanzaExcepcion() {
        RefreshTokenService service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.validateAndGetUserId("x"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void validate_tokenExpirado_lanzaExcepcion() {
        RefreshTokenService service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
        RefreshToken row = new RefreshToken();
        row.setUserId(UUID.randomUUID());
        row.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
        row.setRevoked(false);
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(row));

        assertThatThrownBy(() -> service.validateAndGetUserId("x"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void validate_tokenRevocado_lanzaExcepcion() {
        RefreshTokenService service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
        RefreshToken row = new RefreshToken();
        row.setUserId(UUID.randomUUID());
        row.setExpiresAt(Instant.now().plus(1, ChronoUnit.DAYS));
        row.setRevoked(true);
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(row));

        assertThatThrownBy(() -> service.validateAndGetUserId("x"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void revoke_marcaLaFilaComoRevocada() {
        RefreshTokenService service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
        RefreshToken row = new RefreshToken();
        row.setRevoked(false);
        when(repository.findByTokenHash(anyString())).thenReturn(Optional.of(row));

        service.revoke("x");

        assertThat(row.isRevoked()).isTrue();
        verify(repository).save(row);
    }

    @Test
    void revokeAllForUser_marcaTodosLosTokensActivosComoRevocados() {
        RefreshTokenService service = new RefreshTokenService(repository, SEVEN_DAYS_MS);
        UUID userId = UUID.randomUUID();
        RefreshToken token1 = new RefreshToken();
        token1.setRevoked(false);
        RefreshToken token2 = new RefreshToken();
        token2.setRevoked(false);
        when(repository.findAllByUserIdAndRevokedFalse(userId)).thenReturn(List.of(token1, token2));

        service.revokeAllForUser(userId);

        assertThat(token1.isRevoked()).isTrue();
        assertThat(token2.isRevoked()).isTrue();
        verify(repository).saveAll(List.of(token1, token2));
    }
}
