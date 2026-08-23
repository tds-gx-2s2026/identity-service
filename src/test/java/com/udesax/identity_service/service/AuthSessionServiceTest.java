package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AuthSession;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.repository.AuthSessionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthSessionServiceTest {

    @Mock
    private AuthSessionRepository repository;

    @Test
    void createGeneraUnaSesionActivaParaElUsuario() {
        User user = new User();
        user.setId(UUID.randomUUID());
        when(repository.save(any(AuthSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        AuthSessionService service = new AuthSessionService(repository);

        AuthSession session = service.create(user);

        assertThat(session.getId()).isNotNull();
        assertThat(session.getUserId()).isEqualTo(user.getId());
        assertThat(session.getRevokedAt()).isNull();
        verify(repository).save(session);
    }

    @Test
    void requireActiveRechazaSesionRevocada() {
        UUID userId = UUID.randomUUID();
        AuthSession session = session(userId);
        session.revoke(Instant.now());
        when(repository.findById(session.getId())).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> new AuthSessionService(repository)
                .requireActive(session.getId(), userId))
                .isInstanceOf(InvalidAccessTokenException.class);
    }

    @Test
    void requireActiveRechazaSidDeOtroUsuario() {
        AuthSession session = session(UUID.randomUUID());
        when(repository.findById(session.getId())).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> new AuthSessionService(repository)
                .requireActive(session.getId(), UUID.randomUUID()))
                .isInstanceOf(InvalidAccessTokenException.class);
    }

    @Test
    void revokeAllNuncaReactivaSesionesPrevias() {
        UUID userId = UUID.randomUUID();
        AuthSession first = session(userId);
        AuthSession second = session(userId);
        when(repository.findAllByUserIdAndRevokedAtIsNull(userId)).thenReturn(List.of(first, second));
        AuthSessionService service = new AuthSessionService(repository);

        service.revokeAllForUser(userId);

        assertThat(first.getRevokedAt()).isNotNull();
        assertThat(second.getRevokedAt()).isNotNull();
        ArgumentCaptor<List<AuthSession>> captor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(captor.capture());
        assertThat(captor.getValue()).containsExactly(first, second);
    }

    @Test
    void unaSesionRevocadaNuncaSeReactivaNiCambiaSuFecha() {
        AuthSession session = session(UUID.randomUUID());
        Instant firstRevocation = Instant.now();
        session.revoke(firstRevocation);

        session.revoke(firstRevocation.plusSeconds(60));

        assertThat(session.getRevokedAt()).isEqualTo(firstRevocation);
    }

    private AuthSession session(UUID userId) {
        AuthSession session = new AuthSession();
        session.setId(UUID.randomUUID());
        session.setUserId(userId);
        return session;
    }
}
