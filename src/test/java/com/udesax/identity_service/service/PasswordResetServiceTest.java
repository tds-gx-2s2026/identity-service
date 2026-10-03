package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.NewPasswordSameAsCurrentException;
import com.udesax.identity_service.exception.PasswordResetTokenExpiredException;
import com.udesax.identity_service.exception.PasswordResetTokenNotFoundException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private AuthSessionService authSessionService;

    @Mock
    private PasswordResetEmailSender passwordResetEmailSender;

    @InjectMocks
    private PasswordResetService passwordResetService;

    @Test
    void alPedirReset_generaTokenConVigenciaDe10Minutos() {
        User user = new User();
        user.setEmail("ana@udesa.edu.ar");

        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        passwordResetService.requestPasswordReset("ana@udesa.edu.ar");

        assertThat(user.getPasswordResetToken()).isNotNull();
        assertThat(user.getPasswordResetTokenExpiresAt())
                .isAfter(Instant.now())
                .isBeforeOrEqualTo(Instant.now().plus(Duration.ofMinutes(10)));
    }

    @Test
    void alPedirResetConEmailQueNoExiste_noHaceNadaNiExplota() {
        when(userRepository.findByEmail("noexiste@udesa.edu.ar")).thenReturn(Optional.empty());

        passwordResetService.requestPasswordReset("noexiste@udesa.edu.ar");

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alPedirResetDeUnaCuentaEliminada_noGeneraTokenNiMandaMail() {
        User user = new User();
        user.setEmail("ana@udesa.edu.ar");
        user.setStatus(AccountStatus.DELETED);
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));

        passwordResetService.requestPasswordReset("ana@udesa.edu.ar");

        assertThat(user.getPasswordResetToken()).isNull();
        verify(userRepository, never()).save(any(User.class));
        verify(passwordResetEmailSender, never()).sendResetLink(anyString(), anyString());
    }

    @Test
    void alResetearConTokenDeUnaCuentaEliminada_loTrataComoInexistente() {
        // Token pedido antes de eliminar la cuenta: ya no sirve para cambiar la contraseña.
        User user = new User();
        user.setStatus(AccountStatus.DELETED);
        user.setPasswordResetToken("token-previo");
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        when(userRepository.findByPasswordResetTokenForUpdate("token-previo")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> passwordResetService.resetPassword("token-previo", "NuevaPassword123"))
                .isInstanceOf(PasswordResetTokenNotFoundException.class);

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alPedirResetSuperandoElLimiteDiario_noGeneraOtroTokenNiRevelaLaCuenta() {
        User user = new User();
        user.setEmail("ana@udesa.edu.ar");
        user.setPasswordResetRequestCount(3);
        user.setPasswordResetWindowStart(Instant.now());

        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));

        passwordResetService.requestPasswordReset("ana@udesa.edu.ar");
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alPedirResetConVentanaVencida_reiniciaElContadorYPermiteElPedido() {
        User user = new User();
        user.setEmail("ana@udesa.edu.ar");
        user.setPasswordResetRequestCount(3);
        user.setPasswordResetWindowStart(Instant.now().minus(Duration.ofHours(25)));

        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        passwordResetService.requestPasswordReset("ana@udesa.edu.ar");

        assertThat(user.getPasswordResetRequestCount()).isEqualTo(1);
        assertThat(user.getPasswordResetToken()).isNotNull();
    }

    @Test
    void alResetearConTokenInexistente_lanzaExcepcion() {
        when(userRepository.findByPasswordResetTokenForUpdate("token-invalido")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> passwordResetService.resetPassword("token-invalido", "NuevaPassword123"))
                .isInstanceOf(PasswordResetTokenNotFoundException.class);
    }

    @Test
    void alResetearConTokenVencido_lanzaExcepcion() {
        User user = new User();
        user.setPasswordResetToken("token-valido");
        user.setPasswordResetTokenExpiresAt(Instant.now().minus(Duration.ofMinutes(1)));

        when(userRepository.findByPasswordResetTokenForUpdate("token-valido")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> passwordResetService.resetPassword("token-valido", "NuevaPassword123"))
                .isInstanceOf(PasswordResetTokenExpiredException.class);
    }

    @Test
    void alResetearConPasswordDebil_lanzaExcepcion() {
        User user = new User();
        user.setPasswordResetToken("token-valido");
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        user.setPasswordHash("hash-actual");

        when(userRepository.findByPasswordResetTokenForUpdate("token-valido")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> passwordResetService.resetPassword("token-valido", "debil"))
                .isInstanceOf(InvalidPasswordException.class);
    }

    @Test
    void alResetearConPasswordIgualALaActual_lanzaExcepcion() {
        User user = new User();
        user.setPasswordResetToken("token-valido");
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        user.setPasswordHash("hash-actual");

        when(userRepository.findByPasswordResetTokenForUpdate("token-valido")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123", "hash-actual")).thenReturn(true);

        assertThatThrownBy(() -> passwordResetService.resetPassword("token-valido", "Password123"))
                .isInstanceOf(NewPasswordSameAsCurrentException.class);
    }

    @Test
    void alResetearConDatosValidos_actualizaLaPasswordEInvalidaElToken() {
        User user = new User();
        user.setId(java.util.UUID.randomUUID());
        user.setPasswordResetToken("token-valido");
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        user.setPasswordHash("hash-viejo");

        when(userRepository.findByPasswordResetTokenForUpdate("token-valido")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("PasswordNueva123", "hash-viejo")).thenReturn(false);
        when(passwordEncoder.encode("PasswordNueva123")).thenReturn("hash-nuevo");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        passwordResetService.resetPassword("token-valido", "PasswordNueva123");

        assertThat(user.getPasswordHash()).isEqualTo("hash-nuevo");
        assertThat(user.getPasswordResetToken()).isNull();
        assertThat(user.getPasswordResetTokenExpiresAt()).isNull();
        verify(authSessionService).revokeAllForUser(user.getId());
        verify(refreshTokenService).revokeAllForUser(user.getId());
    }

    @Test
    void alResetearPorEmail_unAdminConTemporalPendienteYaNoDebeCambiarla() {
        User user = new User();
        user.setId(java.util.UUID.randomUUID());
        user.setPasswordResetToken("token-valido");
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        user.setPasswordHash("hash-temporal");
        user.setMustChangePassword(true);
        user.setTemporaryPasswordExpiresAt(Instant.now().plus(Duration.ofHours(3)));

        when(userRepository.findByPasswordResetTokenForUpdate("token-valido")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("PasswordNueva123", "hash-temporal")).thenReturn(false);
        when(passwordEncoder.encode("PasswordNueva123")).thenReturn("hash-nuevo");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        passwordResetService.resetPassword("token-valido", "PasswordNueva123");

        assertThat(user.isMustChangePassword()).isFalse();
        assertThat(user.getTemporaryPasswordExpiresAt()).isNull();
    }

    @Test
    void alPedirResetPorUsernameEncuentraLaCuenta() {
        User user = new User();
        user.setPasswordResetRequestCount(0);
        when(userRepository.findByEmail("@ana")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(user));

        passwordResetService.requestPasswordReset("@Ana");

        assertThat(user.getPasswordResetToken()).isNotBlank();
        verify(userRepository).save(user);
        verify(passwordResetEmailSender).sendResetLink(user.getEmail(), user.getPasswordResetToken());
    }

    @Test
    void alPedirResetPorUsernameSinArroba_encuentraLaCuenta() {
        User user = new User();
        user.setPasswordResetRequestCount(0);
        when(userRepository.findByEmail("ana")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(user));

        passwordResetService.requestPasswordReset("ana");

        assertThat(user.getPasswordResetToken()).isNotBlank();
        verify(userRepository).save(user);
        verify(passwordResetEmailSender).sendResetLink(user.getEmail(), user.getPasswordResetToken());
    }

    @Test
    void alPedirResetPorUsernameSinArrobaEnMayusculas_encuentraLaCuenta() {
        User user = new User();
        user.setPasswordResetRequestCount(0);
        when(userRepository.findByEmail("ana")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(user));

        passwordResetService.requestPasswordReset("ANA");

        assertThat(user.getPasswordResetToken()).isNotBlank();
        verify(userRepository).save(user);
        verify(passwordResetEmailSender).sendResetLink(user.getEmail(), user.getPasswordResetToken());
    }

    @Test
    void validarToken_vigente_noLanzaNiConsumeElToken() {
        User user = new User();
        user.setPasswordResetToken("token-valido");
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        when(userRepository.findByPasswordResetToken("token-valido")).thenReturn(Optional.of(user));

        passwordResetService.validateResetToken("token-valido");

        assertThat(user.getPasswordResetToken()).isEqualTo("token-valido");
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void validarToken_inexistenteOUsado_lanzaNoEncontrado() {
        when(userRepository.findByPasswordResetToken("token-usado")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> passwordResetService.validateResetToken("token-usado"))
                .isInstanceOf(PasswordResetTokenNotFoundException.class);
    }

    @Test
    void validarToken_deCuentaEliminada_loTrataComoInexistente() {
        User user = new User();
        user.setStatus(AccountStatus.DELETED);
        user.setPasswordResetToken("token-previo");
        user.setPasswordResetTokenExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        when(userRepository.findByPasswordResetToken("token-previo")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> passwordResetService.validateResetToken("token-previo"))
                .isInstanceOf(PasswordResetTokenNotFoundException.class);
    }

    @Test
    void validarToken_vencido_lanzaVencido() {
        User user = new User();
        user.setPasswordResetToken("token-vencido");
        user.setPasswordResetTokenExpiresAt(Instant.now().minus(Duration.ofMinutes(1)));
        when(userRepository.findByPasswordResetToken("token-vencido")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> passwordResetService.validateResetToken("token-vencido"))
                .isInstanceOf(PasswordResetTokenExpiredException.class);
    }
}
