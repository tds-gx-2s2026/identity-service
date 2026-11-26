package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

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

    @Mock
    private AuthSessionService authSessionService;

    @Mock
    private AccessTokenValidationService accessTokenValidationService;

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
        when(userRepository.findByUsernameNormalized("@ana@udesa.edu.ar")).thenReturn(Optional.empty());

        // Act + Assert: mensaje genérico
        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void login_passwordIncorrecta_lanzaGenericoEIncrementaContador() {
        User user = activeVerifiedUser();
        user.setFailedLoginAttempts(0);
        arrangeEmail(user);
        when(passwordEncoder.matches("mala", "hash-guardado")).thenReturn(false);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "mala"))
                .isInstanceOf(InvalidCredentialsException.class);

        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);
        assertThat(user.getLastLoginAt()).isNull(); // #172: un intento fallido no es una conexión
        verify(userRepository).save(user);
    }

    @Test
    void login_quintoFallo_bloqueaLaCuenta() {
        User user = activeVerifiedUser();
        user.setFailedLoginAttempts(4); // el próximo fallo es el 5º
        arrangeEmail(user);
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
        arrangeEmail(user);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountLockedException.class);

        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    void login_cuentaSuspendida_lanzaAccountSuspended() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.SUSPENDED);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountSuspendedException.class);
        assertThat(user.getLastLoginAt()).isNull();
    }

    @Test
    void login_cuentaEliminada_respondeComoCredencialesInvalidasSinMirarPasswordNiContar() {
        // #9 CA.1: no puede volver a entrar, pero tampoco se revela que la cuenta existió
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.DELETED);
        user.setLockedUntil(Instant.now().plus(10, ChronoUnit.MINUTES));
        arrangeEmail(user);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(InvalidCredentialsException.class);

        verify(passwordEncoder, never()).matches(anyString(), anyString());
        verify(userRepository, never()).save(any(User.class));
        verify(authSessionService, never()).create(any(User.class));
    }

    @Test
    void login_emailNoVerificado_lanzaEmailNotVerified() {
        User user = activeVerifiedUser();
        user.setEmailVerified(false);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(EmailNotVerifiedException.class);
        assertThat(user.getLastLoginAt()).isNull();
    }

    @Test
    void login_exitoso_devuelveParDeTokensYReseteaContador() {
        User user = activeVerifiedUser();
        user.setFailedLoginAttempts(3);
        user.setLockedUntil(Instant.now().minus(1, ChronoUnit.HOURS)); // lock viejo ya vencido
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        Instant before = Instant.now();
        TokenPair pair = authService.login("ana@udesa.edu.ar", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
        assertThat(pair.refreshToken()).isEqualTo("refresh-tok");
        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.getLockedUntil()).isNull();
        // #172 CA.1: el login exitoso registra la última conexión
        assertThat(user.getLastLoginAt()).isBetween(before, Instant.now());
        verify(userRepository).save(user);
    }

    @Test
    void login_porUsername_funciona() {
        User user = activeVerifiedUser();
        when(userRepository.findByEmail("@ana")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        TokenPair pair = authService.login("@ana", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
    }

    @Test
    void login_porUsernameSinArroba_funciona() {
        User user = activeVerifiedUser();
        when(userRepository.findByEmail("ana")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        TokenPair pair = authService.login("ana", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
    }

    @Test
    void login_porUsernameSinArrobaEnMayusculas_funciona() {
        User user = activeVerifiedUser();
        when(userRepository.findByEmail("ana")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        TokenPair pair = authService.login("ANA", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
    }

    @Test
    void adminLogin_porUsernameSinArroba_funciona() {
        User user = activeVerifiedModerator();
        user.setUsername("@mod");
        user.setUsernameNormalized("@mod");
        when(userRepository.findByEmail("mod")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@mod")).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        TokenPair pair = authService.adminLogin("mod", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
    }

    private User activeVerifiedModerator() {
        User user = activeVerifiedUser();
        user.setRole(Role.MODERATOR);
        return user;
    }

    @Test
    void adminLogin_usuarioInexistente_lanzaCredencialesInvalidas() {
        when(userRepository.findByEmail("mod@udesa.edu.ar")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@mod@udesa.edu.ar")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.adminLogin("mod@udesa.edu.ar", "Password123"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void adminLogin_passwordIncorrecta_lanzaGenericoEIncrementaContadorAdmin() {
        User user = activeVerifiedModerator();
        arrangeEmail(user);
        when(passwordEncoder.matches("mala", "hash-guardado")).thenReturn(false);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "mala"))
                .isInstanceOf(InvalidCredentialsException.class);

        assertThat(user.getAdminFailedLoginAttempts()).isEqualTo(1);
        assertThat(user.getFailedLoginAttempts()).isZero(); // no toca el contador del login móvil
        verify(userRepository).save(user);
    }

    @Test
    void adminLogin_tercerFallo_bloqueaDeInmediatoConAccountLocked() {
        // CA.3 exige que el formulario se bloquee EN el 3er fallo, no en el
        // siguiente intento: por eso ese mismo request debe fallar con
        // AccountLockedException (423), no con el 401 genérico de siempre.
        User user = activeVerifiedModerator();
        user.setAdminFailedLoginAttempts(2); // el próximo fallo es el 3º
        arrangeEmail(user);
        when(passwordEncoder.matches("mala", "hash-guardado")).thenReturn(false);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "mala"))
                .isInstanceOf(AccountLockedException.class)
                .extracting("lockedUntil")
                .isEqualTo(user.getAdminLockedUntil());

        assertThat(user.getAdminLockedUntil()).isNotNull();
        assertThat(user.getAdminLockedUntil()).isAfter(Instant.now().plus(29, ChronoUnit.MINUTES));
        assertThat(user.getAdminFailedLoginAttempts()).isZero();
    }

    @Test
    void adminLogin_cuentaBloqueadaPorAdmin_lanzaAccountLocked_sinChequearPassword() {
        User user = activeVerifiedModerator();
        user.setAdminLockedUntil(Instant.now().plus(10, ChronoUnit.MINUTES));
        arrangeEmail(user);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountLockedException.class);

        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    void adminLogin_bloqueoDeLoginMovilNoAfectaAdminLogin() {
        User user = activeVerifiedModerator();
        user.setLockedUntil(Instant.now().plus(10, ChronoUnit.MINUTES)); // bloqueo del login móvil, no del admin
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        TokenPair pair = authService.adminLogin("ana@udesa.edu.ar", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
    }

    @Test
    void adminLogin_usuarioRegular_lanza403YNoIncrementaContadorAdmin() {
        User user = activeVerifiedUser(); // rol USER
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AdminAccessRequiredException.class);

        assertThat(user.getAdminFailedLoginAttempts()).isZero();
        assertThat(user.getAdminLockedUntil()).isNull();
        assertThat(user.getLastLoginAt()).isNull(); // 403: no hubo sesión
    }

    @Test
    void adminLogin_passwordCorrectaConRolInvalido_reseteaContadorAdmin() {
        User user = activeVerifiedUser(); // rol USER
        user.setAdminFailedLoginAttempts(2);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AdminAccessRequiredException.class);

        assertThat(user.getAdminFailedLoginAttempts()).isZero();
    }

    @Test
    void login_cuentaEnRevision_lanzaAccountUnderReview() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.UNDER_REVIEW);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountUnderReviewException.class);
        assertThat(user.getLastLoginAt()).isNull();
    }

    @Test
    void adminLogin_cuentaEnRevision_lanzaAccountUnderReview() {
        User user = activeVerifiedModerator();
        user.setStatus(AccountStatus.UNDER_REVIEW);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountUnderReviewException.class);
    }

    @Test
    void adminLogin_cuentaSuspendida_lanzaAccountSuspended() {
        User user = activeVerifiedModerator();
        user.setStatus(AccountStatus.SUSPENDED);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(AccountSuspendedException.class);
    }

    @Test
    void adminLogin_cuentaEliminada_respondeComoCredencialesInvalidasSinContarIntentos() {
        User user = activeVerifiedModerator();
        user.setStatus(AccountStatus.DELETED);
        user.setAdminFailedLoginAttempts(2);
        arrangeEmail(user);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Password123"))
                .isInstanceOf(InvalidCredentialsException.class);

        assertThat(user.getAdminFailedLoginAttempts()).isEqualTo(2);
        verify(passwordEncoder, never()).matches(anyString(), anyString());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void adminLogin_moderador_exitoso_devuelveParDeTokensYReseteaContadorAdmin() {
        User user = activeVerifiedModerator();
        user.setAdminFailedLoginAttempts(1);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        Instant before = Instant.now();
        TokenPair pair = authService.adminLogin("ana@udesa.edu.ar", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
        assertThat(pair.refreshToken()).isEqualTo("refresh-tok");
        assertThat(user.getAdminFailedLoginAttempts()).isZero();
        assertThat(user.getAdminLockedUntil()).isNull();
        // #172: el login del Backoffice también cuenta como conexión
        assertThat(user.getLastLoginAt()).isBetween(before, Instant.now());
    }

    @Test
    void adminLogin_superadmin_exitoso() {
        User user = activeVerifiedModerator();
        user.setRole(Role.SUPERADMIN);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        TokenPair pair = authService.adminLogin("ana@udesa.edu.ar", "Password123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
    }

    @Test
    void refresh_tokenValido_rotaYDevuelveNuevoPar() {
        User user = activeVerifiedUser();
        UUID sessionId = UUID.randomUUID();
        RefreshTokenContext context = new RefreshTokenContext(user.getId(), sessionId);
        when(refreshTokenService.inspect("old-refresh")).thenReturn(context);
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(refreshTokenService.consume("old-refresh")).thenReturn(context);
        when(authSessionService.requireActive(sessionId, user.getId())).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("nuevo-access");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("nuevo-refresh");

        TokenPair pair = authService.refresh("old-refresh");

        assertThat(pair.accessToken()).isEqualTo("nuevo-access");
        assertThat(pair.refreshToken()).isEqualTo("nuevo-refresh");
        verify(refreshTokenService).consume("old-refresh");
        // #172: rotar el refresh no es iniciar sesión
        assertThat(user.getLastLoginAt()).isNull();
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void refresh_usuarioEnRevision_lanzaAccountUnderReview() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.UNDER_REVIEW);
        RefreshTokenContext context = new RefreshTokenContext(user.getId(), UUID.randomUUID());
        when(refreshTokenService.inspect("old-refresh")).thenReturn(context);
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.refresh("old-refresh")).isInstanceOf(AccountUnderReviewException.class);

        verify(refreshTokenService, never()).issue(any(User.class), any(UUID.class));
    }

    @Test
    void refresh_usuarioSuspendido_lanzaAccountSuspended() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.SUSPENDED);
        RefreshTokenContext context = new RefreshTokenContext(user.getId(), UUID.randomUUID());
        when(refreshTokenService.inspect("old-refresh")).thenReturn(context);
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.refresh("old-refresh")).isInstanceOf(AccountSuspendedException.class);

        verify(refreshTokenService, never()).issue(any(User.class), any(UUID.class));
    }

    @Test
    void refresh_usuarioEliminado_respondeComoRefreshInvalidoSinConsumirlo() {
        User user = activeVerifiedUser();
        user.setStatus(AccountStatus.DELETED);
        RefreshTokenContext context = new RefreshTokenContext(user.getId(), UUID.randomUUID());
        when(refreshTokenService.inspect("old-refresh")).thenReturn(context);
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.refresh("old-refresh")).isInstanceOf(InvalidRefreshTokenException.class);

        verify(refreshTokenService, never()).consume(anyString());
        verify(refreshTokenService, never()).issue(any(User.class), any(UUID.class));
    }

    @Test
    void refresh_usuarioInexistente_lanzaInvalidRefreshToken() {
        UUID userId = UUID.randomUUID();
        when(refreshTokenService.inspect("old-refresh")).thenReturn(new RefreshTokenContext(userId, UUID.randomUUID()));
        when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.refresh("old-refresh")).isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void refresh_sesionRevocada_devuelveInvalidRefreshToken() {
        User user = activeVerifiedUser();
        UUID sessionId = UUID.randomUUID();
        RefreshTokenContext context = new RefreshTokenContext(user.getId(), sessionId);
        when(refreshTokenService.inspect("old-refresh")).thenReturn(context);
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        when(refreshTokenService.consume("old-refresh")).thenReturn(context);
        when(authSessionService.requireActive(sessionId, user.getId())).thenThrow(new InvalidAccessTokenException());

        assertThatThrownBy(() -> authService.refresh("old-refresh")).isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void logoutRevocaSoloLaSesionAutenticadaYSusRefresh() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AuthenticatedSession authenticated = new AuthenticatedSession(userId, Role.USER, sessionId);
        when(accessTokenValidationService.validateForUpdate("access")).thenReturn(authenticated);

        authService.logout("access");

        verify(authSessionService).revokeSession(sessionId, userId);
        verify(refreshTokenService).revokeAllForSession(sessionId);
    }

    // --- contraseña temporal (#50) ---

    private User pendingModerator(Instant expiresAt) {
        User user = activeVerifiedModerator();
        user.setMustChangePassword(true);
        user.setTemporaryPasswordExpiresAt(expiresAt);
        return user;
    }

    @Test
    void adminLogin_conContrasenaTemporalVigente_exigeCambiarlaSinEmitirTokens() {
        User user = pendingModerator(Instant.now().plus(1, ChronoUnit.HOURS));
        arrangeEmail(user);
        when(passwordEncoder.matches("Temporal1234abcd", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Temporal1234abcd"))
                .isInstanceOf(PasswordChangeRequiredException.class);
        verify(authSessionService, never()).create(any());
        assertThat(user.getLastLoginAt()).isNull();
    }

    @Test
    void adminLogin_conContrasenaTemporalVencida_avisaQueVencio() {
        User user = pendingModerator(Instant.now().minus(1, ChronoUnit.MINUTES));
        arrangeEmail(user);
        when(passwordEncoder.matches("Temporal1234abcd", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.adminLogin("ana@udesa.edu.ar", "Temporal1234abcd"))
                .isInstanceOf(TemporaryPasswordExpiredException.class);
        verify(authSessionService, never()).create(any());
    }

    @Test
    void login_deLaAppConContrasenaTemporal_tampocoEmiteTokens() {
        // Si no, un admin pendiente obtendría tokens con rol administrativo
        // por el login común y se saltearía el cambio obligatorio.
        User user = pendingModerator(Instant.now().plus(1, ChronoUnit.HOURS));
        arrangeEmail(user);
        when(passwordEncoder.matches("Temporal1234abcd", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.login("ana@udesa.edu.ar", "Temporal1234abcd"))
                .isInstanceOf(PasswordChangeRequiredException.class);
        verify(authSessionService, never()).create(any());
    }

    @Test
    void cambioDeTemporal_exitoso_guardaLaNuevaLimpiaElPendienteYEmiteSesion() {
        User user = pendingModerator(Instant.now().plus(1, ChronoUnit.HOURS));
        user.setAdminFailedLoginAttempts(2);
        arrangeEmail(user);
        when(passwordEncoder.matches("Temporal1234abcd", "hash-guardado")).thenReturn(true);
        when(passwordEncoder.encode("NuevaClave123")).thenReturn("hash-nuevo");
        UUID sessionId = UUID.randomUUID();
        when(authSessionService.create(user)).thenReturn(session(user, sessionId));
        when(jwtService.generateAccessToken(user, sessionId)).thenReturn("access-jwt");
        when(refreshTokenService.issue(user, sessionId)).thenReturn("refresh-tok");

        Instant before = Instant.now();
        TokenPair pair = authService.changeTemporaryPassword(
                "ana@udesa.edu.ar", "Temporal1234abcd", "NuevaClave123", "NuevaClave123");

        assertThat(pair.accessToken()).isEqualTo("access-jwt");
        // #172: el cambio de la temporal abre una sesión, así que también es una conexión
        assertThat(user.getLastLoginAt()).isBetween(before, Instant.now());
        assertThat(user.getPasswordHash()).isEqualTo("hash-nuevo");
        assertThat(user.isMustChangePassword()).isFalse();
        assertThat(user.getTemporaryPasswordExpiresAt()).isNull();
        assertThat(user.getAdminFailedLoginAttempts()).isZero();
    }

    @Test
    void cambioDeTemporal_conTemporalIncorrecta_cuentaElIntentoAdmin() {
        User user = pendingModerator(Instant.now().plus(1, ChronoUnit.HOURS));
        arrangeEmail(user);
        when(passwordEncoder.matches("mala", "hash-guardado")).thenReturn(false);

        assertThatThrownBy(() -> authService.changeTemporaryPassword(
                        "ana@udesa.edu.ar", "mala", "NuevaClave123", "NuevaClave123"))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThat(user.getAdminFailedLoginAttempts()).isEqualTo(1);
        assertThat(user.getPasswordHash()).isEqualTo("hash-guardado");
    }

    @Test
    void cambioDeTemporal_tercerFallo_bloquea() {
        User user = pendingModerator(Instant.now().plus(1, ChronoUnit.HOURS));
        user.setAdminFailedLoginAttempts(2);
        arrangeEmail(user);
        when(passwordEncoder.matches("mala", "hash-guardado")).thenReturn(false);

        assertThatThrownBy(() -> authService.changeTemporaryPassword(
                        "ana@udesa.edu.ar", "mala", "NuevaClave123", "NuevaClave123"))
                .isInstanceOf(AccountLockedException.class);
    }

    @Test
    void cambioDeTemporal_vencida_noCambiaNada() {
        User user = pendingModerator(Instant.now().minus(1, ChronoUnit.MINUTES));
        arrangeEmail(user);
        when(passwordEncoder.matches("Temporal1234abcd", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.changeTemporaryPassword(
                        "ana@udesa.edu.ar", "Temporal1234abcd", "NuevaClave123", "NuevaClave123"))
                .isInstanceOf(TemporaryPasswordExpiredException.class);
        assertThat(user.getPasswordHash()).isEqualTo("hash-guardado");
        assertThat(user.isMustChangePassword()).isTrue();
    }

    @Test
    void cambioDeTemporal_sinCambioPendiente_esConflicto() {
        User user = activeVerifiedModerator();
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.changeTemporaryPassword(
                        "ana@udesa.edu.ar", "Password123", "NuevaClave123", "NuevaClave123"))
                .isInstanceOf(PasswordAlreadyChangedException.class);
    }

    @Test
    void cambioDeTemporal_usuarioRegular_esAccesoRestringido() {
        User user = activeVerifiedUser();
        user.setMustChangePassword(true);
        arrangeEmail(user);
        when(passwordEncoder.matches("Password123", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() -> authService.changeTemporaryPassword(
                        "ana@udesa.edu.ar", "Password123", "NuevaClave123", "NuevaClave123"))
                .isInstanceOf(AdminAccessRequiredException.class);
    }

    @Test
    void cambioDeTemporal_validaLaNuevaContrasena() {
        User user = pendingModerator(Instant.now().plus(1, ChronoUnit.HOURS));
        arrangeEmail(user);
        when(passwordEncoder.matches("Temporal1234abcd", "hash-guardado")).thenReturn(true);

        assertThatThrownBy(() ->
                        authService.changeTemporaryPassword("ana@udesa.edu.ar", "Temporal1234abcd", "corta", "corta"))
                .isInstanceOf(InvalidPasswordException.class);
        assertThatThrownBy(() -> authService.changeTemporaryPassword(
                        "ana@udesa.edu.ar", "Temporal1234abcd", "NuevaClave123", "OtraClave123"))
                .isInstanceOf(PasswordConfirmationMismatchException.class);
        assertThatThrownBy(() -> authService.changeTemporaryPassword(
                        "ana@udesa.edu.ar", "Temporal1234abcd", "Temporal1234abcd", "Temporal1234abcd"))
                .isInstanceOf(NewPasswordSameAsCurrentException.class);
        assertThat(user.isMustChangePassword()).isTrue();
    }

    private void arrangeEmail(User user) {
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
    }

    private AuthSession session(User user, UUID sessionId) {
        AuthSession session = new AuthSession();
        session.setId(sessionId);
        session.setUserId(user.getId());
        return session;
    }
}
