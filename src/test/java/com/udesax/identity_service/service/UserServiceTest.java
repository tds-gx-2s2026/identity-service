package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UpdateProfileRequest;
import com.udesax.identity_service.entity.EmailVerificationToken;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.InvalidProfileFieldException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.exception.TermsNotAcceptedException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private EmailVerificationTokenRepository tokenRepository;
    @Mock private VerificationEmailSender verificationEmailSender;
    @InjectMocks private UserService userService;

    @Test
    void alRegistrar_laContrasenaSeGuardaEncriptada() {
        prepareSuccessfulRegistration();
        User result = register(true);
        assertThat(result.getPasswordHash()).isEqualTo("hash-simulado");
        assertThat(result.getPasswordHash()).isNotEqualTo("Password123");
    }

    @Test
    void alRegistrar_conEmailDuplicado_esCaseInsensitive_lanzaExcepcion() {
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(true);
        assertThatThrownBy(() -> userService.register(
                "Ana@UDESA.edu.ar", "Password123", "@ana", "Ana", true))
                .isInstanceOf(EmailAlreadyExistsException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrarConEmailNuevo_seGuardaNormalizadoAMinusculas() {
        prepareSuccessfulRegistration();
        User result = userService.register(
                "Ana@UDESA.edu.ar", "Password123", "@ana", "Ana", true);
        assertThat(result.getEmail()).isEqualTo("ana@udesa.edu.ar");
    }

    @Test
    void alRegistrarConEmailMalFormado_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.register(
                "esto-no-es-un-email", "Password123", "@ana", "Ana", true))
                .isInstanceOf(InvalidEmailFormatException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrarSinAceptarTerminos_lanzaExcepcionYNoGuardaElUsuario() {
        assertThatThrownBy(() -> register(false)).isInstanceOf(TermsNotAcceptedException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrarAceptandoTerminos_guardaLaAceptacionYSuFecha() {
        prepareSuccessfulRegistration();
        User result = register(true);
        assertThat(result.isTermsAccepted()).isTrue();
        assertThat(result.getTermsAcceptedAt()).isNotNull();
    }

    @Test
    void alRegistrar_guardaUsernameYConservaAceptacionDeTerminos() {
        prepareSuccessfulRegistration();

        register(true);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User savedUser = captor.getValue();
        assertThat(savedUser.getUsername()).isEqualTo("@ana");
        assertThat(savedUser.isTermsAccepted()).isTrue();
        assertThat(savedUser.getTermsAcceptedAt()).isNotNull();
    }

    @Test
    void alRegistrarConUsernameInvalido_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.register(
                "ana@udesa.edu.ar", "Password123", "ana", "Ana", true))
                .isInstanceOf(InvalidUsernameFormatException.class);
    }

    @Test
    void alRegistrar_sanitizaElDisplayNameComoTextoPlano() {
        prepareSuccessfulRegistration();

        User result = userService.register(
                "ana@udesa.edu.ar", "Password123", "@ana",
                "<script>alert(1)</script>Ana", true);

        assertThat(result.getDisplayName())
                .isEqualTo("&lt;script&gt;alert(1)&lt;/script&gt;Ana");
    }

    @Test
    void alRegistrarConUsernameDuplicado_lanzaExcepcion() {
        when(userRepository.existsByUsernameIgnoreCase("@ana")).thenReturn(true);
        assertThatThrownBy(() -> register(true)).isInstanceOf(UsernameAlreadyExistsException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrarConPasswordDebil_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.register(
                "ana@udesa.edu.ar", "password", "@ana", "Ana", true))
                .isInstanceOf(InvalidPasswordException.class);
    }

    @Test
    void alRegistrarConCampoObligatorioVacio_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.register(
                " ", "Password123", "@ana", "Ana", true))
                .isInstanceOf(InvalidRegistrationFieldException.class);
    }

    @Test
    void alRegistrar_creaCuentaNoVerificadaYTokenValidoPor24Horas() {
        prepareSuccessfulRegistration();
        User result = register(true);
        ArgumentCaptor<EmailVerificationToken> captor =
                ArgumentCaptor.forClass(EmailVerificationToken.class);
        verify(tokenRepository).save(captor.capture());
        EmailVerificationToken token = captor.getValue();
        assertThat(result.isEmailVerified()).isFalse();
        assertThat(token.getUser()).isSameAs(result);
        assertThat(token.getExpiresAt()).isEqualTo(token.getCreatedAt().plusSeconds(86_400));
        verify(verificationEmailSender).sendVerificationToken(result.getEmail(), token.getToken());
    }

    @Test
    void alVerificarTokenVigente_activaLaCuentaEInvalidaElToken() {
        User user = new User();
        EmailVerificationToken token = EmailVerificationToken.create(user, "token-vigente");
        when(tokenRepository.findByToken("token-vigente")).thenReturn(Optional.of(token));
        userService.verifyEmail("token-vigente");
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(token.isUsed()).isTrue();
        verify(userRepository).save(user);
        verify(tokenRepository).save(token);
    }

    @Test
    void alVerificarTokenExpirado_lanzaExcepcion() {
        User user = new User();
        Instant createdAt = Instant.now().minusSeconds(90_000);
        EmailVerificationToken token = EmailVerificationToken.create(
                user, "token-expirado", createdAt, createdAt.plusSeconds(86_400));
        when(tokenRepository.findByToken("token-expirado")).thenReturn(Optional.of(token));
        assertThatThrownBy(() -> userService.verifyEmail("token-expirado"))
                .isInstanceOf(EmailVerificationTokenExpiredException.class);
        assertThat(user.isEmailVerified()).isFalse();
    }

    @Test
    void alReenviarVerificacion_invalidaTokenAnteriorYGeneraUnoNuevo() {
        User user = new User();
        user.setEmail("ana@udesa.edu.ar");
        EmailVerificationToken previousToken = EmailVerificationToken.create(user, "token-anterior");
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));
        when(tokenRepository.findAllByUserAndUsedFalse(user)).thenReturn(java.util.List.of(previousToken));

        userService.resendVerification("Ana@UDESA.edu.ar");

        assertThat(previousToken.isUsed()).isTrue();
        verify(tokenRepository).save(previousToken);
        verify(tokenRepository, org.mockito.Mockito.times(2)).save(any(EmailVerificationToken.class));
        verify(verificationEmailSender).sendVerificationToken(
                org.mockito.ArgumentMatchers.eq("ana@udesa.edu.ar"), any(String.class));
    }

    @Test
    void alActualizarPerfil_modificaCamposEditablesYConservaElEmail() {
        UUID userId = UUID.randomUUID();
        User user = existingUser(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        User result = userService.updateProfile(userId,
                new UpdateProfileRequest("@anita", "Ana Nueva", "Backend y café"));

        assertThat(result.getUsername()).isEqualTo("@anita");
        assertThat(result.getDisplayName()).isEqualTo("Ana Nueva");
        assertThat(result.getBio()).isEqualTo("Backend y café");
        assertThat(result.getEmail()).isEqualTo("ana@udesa.edu.ar");
        verify(userRepository).save(user);
    }

    @Test
    void alActualizarPerfilDeUsuarioInexistente_lanzaExcepcion() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateProfile(userId,
                new UpdateProfileRequest("@anita", "Ana", "Bio")))
                .isInstanceOf(UserNotFoundException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alActualizarPerfilConUsernameNuloVacioOEnBlanco_lanzaExcepcion() {
        String[] invalidUsernames = {null, "", " ", "   "};

        for (String username : invalidUsernames) {
            assertThatThrownBy(() -> userService.updateProfile(UUID.randomUUID(),
                    new UpdateProfileRequest(username, "Ana", "Bio")))
                    .isInstanceOf(InvalidProfileFieldException.class);
        }
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alActualizarPerfilConUsernameDeFormatoInvalido_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.updateProfile(UUID.randomUUID(),
                new UpdateProfileRequest("ana", "Ana", "Bio")))
                .isInstanceOf(InvalidUsernameFormatException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alActualizarPerfilConUsernameUsadoPorOtroUsuario_lanzaExcepcion() {
        UUID userId = UUID.randomUUID();
        User user = existingUser(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameIgnoreCaseAndIdNot("@ANITA", userId))
                .thenReturn(true);

        assertThatThrownBy(() -> userService.updateProfile(userId,
                new UpdateProfileRequest("@ANITA", "Ana", "Bio")))
                .isInstanceOf(UsernameAlreadyExistsException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alActualizarPerfilConBioMayorA160Caracteres_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.updateProfile(UUID.randomUUID(),
                new UpdateProfileRequest("@anita", "Ana", "a".repeat(161))))
                .isInstanceOf(InvalidProfileFieldException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alActualizarPerfil_sanitizaDisplayNameYBioComoTextoPlano() {
        UUID userId = UUID.randomUUID();
        User user = existingUser(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        User result = userService.updateProfile(userId, new UpdateProfileRequest(
                "@anita",
                "<img src=x onerror=alert(1)>Ana",
                "<script>alert(1)</script>"));

        assertThat(result.getUsername()).isEqualTo("@anita");
        assertThat(result.getDisplayName())
                .isEqualTo("&lt;img src=x onerror=alert(1)&gt;Ana");
        assertThat(result.getBio())
                .isEqualTo("&lt;script&gt;alert(1)&lt;/script&gt;");
    }

    @Test
    void alActualizarPerfilConHtmlEnUsername_rechazaElFormato() {
        assertThatThrownBy(() -> userService.updateProfile(UUID.randomUUID(),
                new UpdateProfileRequest("@ana<script>", "Ana", "Bio")))
                .isInstanceOf(InvalidUsernameFormatException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alEditarLeerYVolverAEditar_noDuplicaElEscapeHtml() {
        UUID userId = UUID.randomUUID();
        User user = existingUser(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);
        String bioOf160Characters = "<".repeat(160);

        User firstUpdate = userService.updateProfile(userId, new UpdateProfileRequest(
                "@anita", "<b>Ana</b>", bioOf160Characters));
        String escapedDisplayName = firstUpdate.getDisplayName();
        String escapedBio = firstUpdate.getBio();

        User secondUpdate = userService.updateProfile(userId, new UpdateProfileRequest(
                firstUpdate.getUsername(), escapedDisplayName, escapedBio));

        assertThat(secondUpdate.getDisplayName()).isEqualTo(escapedDisplayName);
        assertThat(secondUpdate.getBio()).isEqualTo(escapedBio);
    }

    private void prepareSuccessfulRegistration() {
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("@ana")).thenReturn(false);
        when(passwordEncoder.encode("Password123")).thenReturn("hash-simulado");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private User register(boolean termsAccepted) {
        return userService.register(
                "ana@udesa.edu.ar", "Password123", "@ana", "Ana", termsAccepted);
    }

    private User existingUser(UUID userId) {
        User user = new User();
        user.setId(userId);
        user.setEmail("ana@udesa.edu.ar");
        user.setPasswordHash("hash-simulado");
        user.setUsername("@ana");
        user.setDisplayName("Ana");
        return user;
    }
}
