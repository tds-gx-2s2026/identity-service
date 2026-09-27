package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.EmailVerificationToken;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.exception.TermsNotAcceptedException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.dto.UpdatePrivacyRequest;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private EmailVerificationTokenRepository tokenRepository;
    @Mock private VerificationEmailSender verificationEmailSender;
    @Mock private RestTemplate restTemplate;
    @InjectMocks private UserService userService;

    @Test
    void activeUsersPreservaElOrdenSolicitadoYOmitieCuentasNoActivasOInexistentes() {
        UUID firstId = UUID.randomUUID();
        UUID suspendedId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        UUID lastId = UUID.randomUUID();
        User first = user(firstId, AccountStatus.ACTIVE);
        User suspended = user(suspendedId, AccountStatus.SUSPENDED);
        User last = user(lastId, AccountStatus.ACTIVE);
        when(userRepository.findAllById(List.of(lastId, suspendedId, missingId, firstId)))
                .thenReturn(List.of(first, suspended, last));

        assertThat(userService.activeUsers(List.of(lastId, suspendedId, missingId, firstId)))
                .containsExactly(last, first);
    }

    @Test
    void activeUserConUsuarioInexistenteLanzaUserNotFound() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.activeUser(userId))
                .isInstanceOf(UserNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "DELETED"})
    void activeUserConUsuarioNoActivoLanzaAccountSuspended(AccountStatus status) {
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.of(user(userId, status)));

        assertThatThrownBy(() -> userService.activeUser(userId))
                .isInstanceOf(AccountSuspendedException.class);
    }

    private User user(UUID id, AccountStatus status) {
        User user = new User();
        user.setId(id);
        user.setStatus(status);
        return user;
    }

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
    void alRegistrarConUsernameInvalido_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.register(
                "ana@udesa.edu.ar", "Password123", "ana", "Ana", true))
                .isInstanceOf(InvalidUsernameFormatException.class);
    }

    @Test
    void alRegistrarConUsernameDuplicado_lanzaExcepcion() {
        when(userRepository.existsByUsernameNormalized("@ana")).thenReturn(true);
        assertThatThrownBy(() -> register(true)).isInstanceOf(UsernameAlreadyExistsException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrar_conUsernameDuplicadoCaseInsensitive_lanzaExcepcion() {
        when(userRepository.existsByEmail("john@udesa.edu.ar")).thenReturn(false);
        when(userRepository.existsByUsernameNormalized("@johndoe")).thenReturn(true);
        assertThatThrownBy(() -> userService.register(
                "john@udesa.edu.ar", "Password123", "@JohnDoe", "John", true))
                .isInstanceOf(UsernameAlreadyExistsException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrar_preservaCapitalizacionDisplayYNormalizaParaUnicidad() {
        when(userRepository.existsByEmail("john@udesa.edu.ar")).thenReturn(false);
        when(userRepository.existsByUsernameNormalized("@johndoe")).thenReturn(false);
        when(passwordEncoder.encode("Password123")).thenReturn("hash-simulado");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User resultado = userService.register(
                "john@udesa.edu.ar", "Password123", "@JohnDoe", "John", true);

        assertThat(resultado.getUsername()).isEqualTo("@JohnDoe");
        assertThat(resultado.getUsernameNormalized()).isEqualTo("@johndoe");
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
    void alPasarDePrivadaAPublica_envianElHeaderDeApiKeyInternoAlAceptarFollows() {
        UUID userId = UUID.randomUUID();
        User user = user(userId, AccountStatus.ACTIVE);
        user.setPrivate(true);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        ReflectionTestUtils.setField(userService, "socialServiceBaseUrl", "http://social-service");
        ReflectionTestUtils.setField(userService, "internalApiKey", "service-secret");

        userService.updatePrivacy(userId, new UpdatePrivacyRequest(false));

        ArgumentCaptor<HttpEntity> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).postForEntity(
                eq("http://social-service/internal/users/" + userId + "/accept-pending-follows"),
                captor.capture(),
                eq(Void.class));
        assertThat(captor.getValue().getHeaders().getFirst("X-Internal-Api-Key"))
                .isEqualTo("service-secret");
    }

    @Test
    void alPasarDePrivadaAPublica_seAceptanLosFollowsDespuesDelCommit() {
        // La llamada a social sale DESPUES del commit: el RestTemplate tiene
        // read timeout, y si se cortara la respuesta estando dentro de la
        // transaccion el rollback revertiria un cambio de privacidad que social
        // ya dio por hecho. initSynchronization() simula la transaccion activa
        // que Spring abre en produccion por el @Transactional del metodo.
        UUID userId = UUID.randomUUID();
        User user = user(userId, AccountStatus.ACTIVE);
        user.setPrivate(true);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        ReflectionTestUtils.setField(userService, "socialServiceBaseUrl", "http://social-service");
        ReflectionTestUtils.setField(userService, "internalApiKey", "service-secret");

        TransactionSynchronizationManager.initSynchronization();
        try {
            userService.updatePrivacy(userId, new UpdatePrivacyRequest(false));

            verify(restTemplate, never()).postForEntity(any(String.class), any(), any());
            List<TransactionSynchronization> pending =
                    TransactionSynchronizationManager.getSynchronizations();
            assertThat(pending).hasSize(1);
            pending.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(restTemplate).postForEntity(
                eq("http://social-service/internal/users/" + userId + "/accept-pending-follows"),
                any(HttpEntity.class),
                eq(Void.class));
    }

    @Test
    void alReintentarPonerPublicaUnaCuentaYaPublica_seVuelvenAAceptarLosFollows() {
        // Review de #42: si la llamada post-commit a social falla, isPrivate=false
        // ya quedo persistido. El reintento del cliente llega con la cuenta ya
        // publica; si solo se propagara en la transicion privada -> publica, los
        // pendientes quedarian sin aceptar para siempre. Social acepta de forma
        // idempotente, asi que repetir la llamada es seguro.
        UUID userId = UUID.randomUUID();
        User user = user(userId, AccountStatus.ACTIVE);
        user.setPrivate(false);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        ReflectionTestUtils.setField(userService, "socialServiceBaseUrl", "http://social-service");
        ReflectionTestUtils.setField(userService, "internalApiKey", "service-secret");

        userService.updatePrivacy(userId, new UpdatePrivacyRequest(false));

        verify(restTemplate).postForEntity(
                eq("http://social-service/internal/users/" + userId + "/accept-pending-follows"),
                any(HttpEntity.class),
                eq(Void.class));
    }

    @Test
    void alPasarDePublicaAPrivada_noSeAceptanFollowsPendientes() {
        UUID userId = UUID.randomUUID();
        User user = user(userId, AccountStatus.ACTIVE);
        user.setPrivate(false);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        userService.updatePrivacy(userId, new UpdatePrivacyRequest(true));

        verify(restTemplate, never()).postForEntity(any(String.class), any(), any());
    }

    private void prepareSuccessfulRegistration() {
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(false);
        when(userRepository.existsByUsernameNormalized("@ana")).thenReturn(false);
        when(passwordEncoder.encode("Password123")).thenReturn("hash-simulado");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private User register(boolean termsAccepted) {
        return userService.register(
                "ana@udesa.edu.ar", "Password123", "@ana", "Ana", termsAccepted);
    }
}
