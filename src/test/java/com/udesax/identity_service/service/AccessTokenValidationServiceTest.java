package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AuthSession;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessTokenValidationServiceTest {

    @Mock JwtService jwtService;
    @Mock UserRepository userRepository;
    @Mock AuthSessionService authSessionService;
    @InjectMocks AccessTokenValidationService service;

    @Test
    void devuelveSubRoleActualYSid() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User user = activeUser(userId, Role.MODERATOR);
        AuthSession session = new AuthSession();
        session.setId(sessionId);
        session.setUserId(userId);
        when(jwtService.parseAccessToken("access"))
                .thenReturn(new AccessTokenIdentity(userId, sessionId));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(authSessionService.requireActive(sessionId, userId)).thenReturn(session);

        AuthenticatedSession result = service.validate("access");

        assertThat(result.sub()).isEqualTo(userId);
        assertThat(result.role()).isEqualTo(Role.MODERATOR);
        assertThat(result.sid()).isEqualTo(sessionId);
    }

    @Test
    void ignoraElRoleDelJwtYUsaElActualDeDb() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        when(jwtService.parseAccessToken("access"))
                .thenReturn(new AccessTokenIdentity(userId, sessionId));
        when(userRepository.findById(userId)).thenReturn(Optional.of(activeUser(userId, Role.SUPERADMIN)));
        when(authSessionService.requireActive(sessionId, userId)).thenReturn(new AuthSession());

        assertThat(service.validate("access").role()).isEqualTo(Role.SUPERADMIN);
    }

    @Test
    void tokenCriptograficamenteInvalidoEsUnauthorizedGenerico() {
        when(jwtService.parseAccessToken("bad")).thenThrow(new JwtException("detalle sensible") { });

        assertThatThrownBy(() -> service.validate("bad"))
                .isInstanceOf(InvalidAccessTokenException.class)
                .hasMessage("Token de acceso inválido");
    }

    @Test
    void usuarioNoActivoEsUnauthorized() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User user = activeUser(userId, Role.USER);
        user.setStatus(AccountStatus.SUSPENDED);
        when(jwtService.parseAccessToken("access"))
                .thenReturn(new AccessTokenIdentity(userId, sessionId));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.validate("access"))
                .isInstanceOf(InvalidAccessTokenException.class);
    }

    @Test
    void lockedUntilNoInvalidaUnaSesionActiva() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User user = activeUser(userId, Role.USER);
        user.setLockedUntil(java.time.Instant.now().plusSeconds(300));
        when(jwtService.parseAccessToken("access"))
                .thenReturn(new AccessTokenIdentity(userId, sessionId));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(authSessionService.requireActive(sessionId, userId)).thenReturn(new AuthSession());

        assertThat(service.validate("access").sub()).isEqualTo(userId);
    }

    @Test
    void falloDePersistenciaNoSeDisfrazaComoTokenInvalido() {
        UUID userId = UUID.randomUUID();
        when(jwtService.parseAccessToken("access"))
                .thenReturn(new AccessTokenIdentity(userId, UUID.randomUUID()));
        when(userRepository.findById(userId))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        assertThatThrownBy(() -> service.validate("access"))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void stateLookupUsesCurrentRoleAndDoesNotParseJWT() {
        UUID sub = UUID.randomUUID(); UUID sid = UUID.randomUUID();
        when(userRepository.findById(sub)).thenReturn(Optional.of(activeUser(sub, Role.SUPERADMIN)));
        when(authSessionService.requireActive(sid, sub)).thenReturn(new AuthSession());
        assertThat(service.validateState(new AccessTokenIdentity(sub, sid)).role()).isEqualTo(Role.SUPERADMIN);
        org.mockito.Mockito.verifyNoInteractions(jwtService);
    }

    @Test
    void stateLookupRejectsInactiveAndMissingUsers() {
        for (AccountStatus status : AccountStatus.values()) {
            if (status == AccountStatus.ACTIVE) continue;
            UUID sub = UUID.randomUUID(); User user = activeUser(sub, Role.USER); user.setStatus(status);
            when(userRepository.findById(sub)).thenReturn(Optional.of(user));
            assertThatThrownBy(() -> service.validateState(new AccessTokenIdentity(sub, UUID.randomUUID())))
                .isInstanceOf(InvalidAccessTokenException.class);
        }
        assertThatThrownBy(() -> service.validateState(new AccessTokenIdentity(UUID.randomUUID(), UUID.randomUUID())))
            .isInstanceOf(InvalidAccessTokenException.class);
    }

    @Test
    void stateLookupRejectsInactiveOrUnownedSession() {
        UUID sub = UUID.randomUUID(); UUID sid = UUID.randomUUID();
        when(userRepository.findById(sub)).thenReturn(Optional.of(activeUser(sub, Role.USER)));
        when(authSessionService.requireActive(sid, sub)).thenThrow(new InvalidAccessTokenException());
        assertThatThrownBy(() -> service.validateState(new AccessTokenIdentity(sub, sid)))
            .isInstanceOf(InvalidAccessTokenException.class);
    }

    private User activeUser(UUID id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        user.setStatus(AccountStatus.ACTIVE);
        return user;
    }
}
