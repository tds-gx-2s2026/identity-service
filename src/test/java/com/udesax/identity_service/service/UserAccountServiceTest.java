package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UpdateProfileRequest;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.RestTemplate;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserAccountServiceTest {
    @Mock
    UserRepository userRepository;
    @Mock
    PasswordEncoder passwordEncoder;
    @Mock
    EmailVerificationTokenRepository tokenRepository;
    @Mock
    VerificationEmailSender verificationEmailSender;
    @Mock
    RefreshTokenService refreshTokenService;
    @Mock
    AuthSessionService authSessionService;
    @Mock
    ImageCleanup imageCleanup;
    @Mock
    RestTemplate restTemplate;
    UserService service;
    User user;
    UUID userId;

    @BeforeEach
    void setUp() {
        service = new UserService(userRepository, passwordEncoder, tokenRepository,
                verificationEmailSender, refreshTokenService, authSessionService, imageCleanup,
                restTemplate);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmail("ana@udesa.edu.ar");
        user.setUsername("@ana");
        user.setUsernameNormalized("@ana");
        user.setPasswordHash("hash");
    }

    @Test
    void actualizaPerfilSanitizaYNoCambiaEmail() {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);
        User updated = service.updateProfile(userId,
                new UpdateProfileRequest("@Anita", "<b>Ana</b>", "<script>x</script>"));
        assertThat(updated.getUsernameNormalized()).isEqualTo("@anita");
        assertThat(updated.getDisplayName()).isEqualTo("&lt;b&gt;Ana&lt;/b&gt;");
        assertThat(updated.getBio()).isEqualTo("&lt;script&gt;x&lt;/script&gt;");
        assertThat(updated.getEmail()).isEqualTo("ana@udesa.edu.ar");
    }

    @Test
    void rechazaUsernameDeOtroUsuario() {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameNormalizedAndIdNot("@otra", userId)).thenReturn(true);
        assertThatThrownBy(() -> service.updateProfile(userId,
                new UpdateProfileRequest("@otra", "Ana", "bio")))
                .isInstanceOf(UsernameAlreadyExistsException.class);
    }

    @Test
    void eliminaCuentaConPasswordActualYRevocaSesiones() {
        when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Actual123", "hash")).thenReturn(true);
        service.deleteAccount(userId, "Actual123");
        assertThat(user.getStatus()).isEqualTo(AccountStatus.DELETED);
        verify(authSessionService).revokeAllForUser(userId);
        verify(refreshTokenService).revokeAllForUser(userId);
        verify(imageCleanup, times(2)).deleteAfterCommit(null);
        verify(userRepository).save(user);
    }

    @Test
    void noEliminaCuentaConPasswordIncorrecta() {
        when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("mala", "hash")).thenReturn(false);
        assertThatThrownBy(() -> service.deleteAccount(userId, "mala"))
                .isInstanceOf(InvalidCredentialsException.class);
        verifyNoInteractions(authSessionService, refreshTokenService);
        verify(userRepository, never()).save(user);
    }

    @Test
    void suspensionRevocaTodasLasSesionesYReactivacionNoLasRevive() {
        when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));
        service.changeAccountStatus(userId, AccountStatus.SUSPENDED);

        assertThat(user.getStatus()).isEqualTo(AccountStatus.SUSPENDED);
        verify(authSessionService).revokeAllForUser(userId);
        verify(refreshTokenService).revokeAllForUser(userId);

        service.changeAccountStatus(userId, AccountStatus.ACTIVE);

        assertThat(user.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        verifyNoMoreInteractions(authSessionService, refreshTokenService);
    }
}
