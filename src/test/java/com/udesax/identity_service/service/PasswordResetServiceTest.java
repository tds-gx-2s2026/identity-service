package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.TooManyPasswordResetRequestsException;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import com.udesax.identity_service.exception.TooManyPasswordResetRequestsException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock
    private UserRepository userRepository;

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
    void alPedirResetSuperandoElLimiteDiario_lanzaExcepcion() {
        User user = new User();
        user.setEmail("ana@udesa.edu.ar");
        user.setPasswordResetRequestCount(3);
        user.setPasswordResetWindowStart(Instant.now());

        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> passwordResetService.requestPasswordReset("ana@udesa.edu.ar"))
                .isInstanceOf(TooManyPasswordResetRequestsException.class);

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
}