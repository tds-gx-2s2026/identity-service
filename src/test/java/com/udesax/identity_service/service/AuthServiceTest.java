package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;
    @Mock
    private RefreshTokenService refreshTokenService;

    @InjectMocks
    private AuthService authService;

    private User activeVerifiedUser() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("ana@udesa.edu.ar");
        user.setUsername("@ana");
        user.setUsernameNormalized("@ana");
        user.setPasswordHash("hash-guardado");
        user.setRole(Role.USER);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        return user;
    }

    @Test
    void login_usuarioInexistente_lanzaCredencialesInvalidas() {
        // Arrange: ni por email ni por username aparece
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("ana@udesa.edu.ar")).thenReturn(Optional.empty());

        // Act + Assert: mensaje genérico
        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void login_passwordIncorrecta_lanzaGenericoEIncrementaContador() {
        User user = activeVerifiedUser();
        user.setFailedLoginAttempts(0);
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("mala", "hash-guardado")).thenReturn(false);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "mala"))
                .isInstanceOf(InvalidCredentialsException.class);

        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);
        verify(userRepository).save(user);
    }

    @Test
    void login_quintoFallo_bloqueaLaCuenta() {
        User user = activeVerifiedUser();
        user.setFailedLoginAttempts(4); // el próximo fallo es el 5º
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("mala", "hash-guardado")).thenReturn(false);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "mala"))
                .isInstanceOf(InvalidCredentialsException.class);

        assertThat(user.getLockedUntil()).isNotNull();
        assertThat(user.getLockedUntil()).isAfter(Instant.now());
        assertThat(user.getFailedLoginAttempts()).isZero(); // contador reseteado al bloquear
    }

    @Test
    void login_cuentaBloqueada_lanzaAccountLocked_sinChequearPassword() {
        User user = activeVerifiedUser();
        user.setLockedUntil(Instant.now().plus(10, ChronoUnit.MINUTES));
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountLockedException.class);

        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    void login_cuentaSuspendida_lanzaAccountSuspended() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.SUSPENDED);
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountSuspendedException.class);
    }

    @Test
    void login_cuentaEliminada_lanzaAccountSuspended() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.DELETED);
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountSuspendedException.class);
    }

    @Test
    void login_emailNoVerificado_lanzaEmailNotVerified() {
        User user = activeVerifiedUser();
        user.setEmailVerified(false);
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(EmailNotVerifiedException.class);
    }

    @Test
    void login_exitoso_devuelveParDeTokensYReseteaContador() {
        User user = activeVerifiedUser();
        user.setFailedLoginAttempts(3);
        user.setLockedUntil(Instant.now().minus(1, ChronoUnit.HOURS)); // lock viejo ya vencido
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        when(jwtService.generateAccessToken(user)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user)).thenReturn("refresh-tok");

        TokenPair pair = authService.login("ana@udesa.edu.ar", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
        assertThat(pair.refreshToken()).isEqualTo("refresh-tok");
        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.getLockedUntil()).isNull();
        verify(userRepository).save(user);
    }

    @Test
    void login_porUsername_funciona() {
        User user = activeVerifiedUser();
        when(userRepository.findByEmail("@ana")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        when(jwtService.generateAccessToken(user)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user)).thenReturn("refresh-tok");

        TokenPair pair = authService.login("@ana", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
    }

    @Test
    void refresh_tokenValido_rotaYDevuelveNuevoPar() {
        User user = activeVerifiedUser();
        when(refreshTokenService.validateAndGetUserId("old-refresh")).thenReturn(user.getId());
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(jwtService.generateAccessToken(user)).thenReturn("nuevo-access");
        when(refreshTokenService.issue(user)).thenReturn("nuevo-refresh");

        TokenPair pair = authService.refresh("old-refresh");

        assertThat(pair.accessToken()).isEqualTo("nuevo-access");
        assertThat(pair.refreshToken()).isEqualTo("nuevo-refresh");
        verify(refreshTokenService).revoke("old-refresh"); // rotación: el viejo se revoca
    }

    @Test
    void refresh_usuarioSuspendido_lanzaAccountSuspended() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.SUSPENDED);
        when(refreshTokenService.validateAndGetUserId("old-refresh")).thenReturn(user.getId());
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.refresh("old-refresh"))
                .isInstanceOf(AccountSuspendedException.class);

        verify(refreshTokenService, never()).issue(any(User.class));
    }

    @Test
    void refresh_usuarioInexistente_lanzaInvalidRefreshToken() {
        UUID userId = UUID.randomUUID();
        when(refreshTokenService.validateAndGetUserId("old-refresh")).thenReturn(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refresh("old-refresh"))
                .isInstanceOf(com.udesax.identity_service.exception.InvalidRefreshTokenException.class);
    }
}
