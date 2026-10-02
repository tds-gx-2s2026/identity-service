package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.udesax.identity_service.dto.ChangePasswordRequest;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.PasswordConfirmationMismatchException;
import com.udesax.identity_service.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class PasswordChangeServiceTest {
    @Mock
    UserService userService;

    @Mock
    UserRepository userRepository;

    @Mock
    PasswordEncoder passwordEncoder;

    @Mock
    RefreshTokenService refreshTokenService;

    @Mock
    AuthSessionService authSessionService;

    @Mock
    SecurityNotificationSender notificationSender;

    PasswordChangeService service;
    User user;
    UUID userId;

    @BeforeEach
    void setUp() {
        service = new PasswordChangeService(
                userService,
                userRepository,
                passwordEncoder,
                refreshTokenService,
                authSessionService,
                notificationSender);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        user.setEmail("ana@udesa.edu.ar");
        user.setPasswordHash("old-hash");
        when(userService.activeUserForUpdate(userId)).thenReturn(user);
    }

    @Test
    void cambiaPasswordRevocaSesionesYNotifica() {
        when(passwordEncoder.matches("Actual123", "old-hash")).thenReturn(true);
        when(passwordEncoder.matches("Nueva123", "old-hash")).thenReturn(false);
        when(passwordEncoder.encode("Nueva123")).thenReturn("new-hash");

        service.change(userId, new ChangePasswordRequest("Actual123", "Nueva123", "Nueva123"));

        assertThat(user.getPasswordHash()).isEqualTo("new-hash");
        verify(authSessionService).revokeAllForUser(userId);
        verify(refreshTokenService).revokeAllForUser(userId);
        verify(notificationSender).sendPasswordChanged(user.getEmail());
    }

    @Test
    void rechazaConfirmacionDistinta() {
        when(passwordEncoder.matches("Actual123", "old-hash")).thenReturn(true);
        assertThatThrownBy(() -> service.change(userId, new ChangePasswordRequest("Actual123", "Nueva123", "Otra123")))
                .isInstanceOf(PasswordConfirmationMismatchException.class);
        verifyNoInteractions(authSessionService, refreshTokenService, notificationSender);
    }

    @Test
    void tercerFalloBloqueaQuinceMinutos() {
        user.setFailedPasswordChangeAttempts(2);
        when(passwordEncoder.matches("mala", "old-hash")).thenReturn(false);
        assertThatThrownBy(() -> service.change(userId, new ChangePasswordRequest("mala", "Nueva123", "Nueva123")))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThat(user.getLockedUntil()).isNotNull();
        assertThat(user.getFailedPasswordChangeAttempts()).isZero();
        verify(userRepository).save(user);
    }
}
