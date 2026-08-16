package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void alRegistrar_laContrasenaSeGuardaEncriptada() {
        // Arrange: preparamos el escenario falso
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(false);
        when(passwordEncoder.encode("Password123")).thenReturn("hash-simulado");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act: ejecutamos lo que queremos probar
        User resultado = userService.register("ana@udesa.edu.ar", "Password123", "@ana", "Ana");

        // Assert: verificamos el resultado esperado
        assertThat(resultado.getPasswordHash()).isEqualTo("hash-simulado");
        assertThat(resultado.getPasswordHash()).isNotEqualTo("Password123");
    }

    @Test
    void alRegistrar_conEmailDuplicado_esCaseInsensitive_lanzaExcepcion() {
        // Arrange: el repo "ya tiene" este email guardado en minúsculas
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(true);

        // Act + Assert: intentamos registrar con mayúsculas distintas
        assertThatThrownBy(() -> userService.register("Ana@UDESA.edu.ar", "Password123", "@ana", "Ana"))
                .isInstanceOf(EmailAlreadyExistsException.class);

        // Verificamos que nunca se llegó a guardar (sin duplicados colados)
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrarConEmailNuevo_seGuardaNormalizadoAMinusculas() {
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(false);
        when(passwordEncoder.encode("Password123")).thenReturn("hash-simulado");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User resultado = userService.register("Ana@UDESA.edu.ar", "Password123", "@ana", "Ana");

        assertThat(resultado.getEmail()).isEqualTo("ana@udesa.edu.ar");
    }

    @Test
    void alRegistrarConEmailMalFormado_lanzaExcepcion() {
        assertThatThrownBy(() -> userService.register("esto-no-es-un-email", "Password123", "@ana", "Ana"))
                .isInstanceOf(InvalidEmailFormatException.class);

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrar_conUsernameDuplicado_lanzaExcepcion() {
        // Arrange: el email es nuevo, pero el username ya está tomado
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(false);
        when(userRepository.existsByUsernameNormalized("@ana")).thenReturn(true);

        // Act + Assert: debe rechazar por username duplicado
        assertThatThrownBy(() -> userService.register("ana@udesa.edu.ar", "Password123", "@ana", "Ana"))
                .isInstanceOf(UsernameAlreadyExistsException.class);

        // Y nunca debe guardar
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrar_conUsernameDuplicadoCaseInsensitive_lanzaExcepcion() {
        // Arrange: ya existe alguien cuyo username normalizado es "@johndoe"
        when(userRepository.existsByEmail("john@udesa.edu.ar")).thenReturn(false);
        when(userRepository.existsByUsernameNormalized("@johndoe")).thenReturn(true);

        // Act + Assert: registrar "@JohnDoe" debe colisionar (misma identidad)
        assertThatThrownBy(() -> userService.register("john@udesa.edu.ar", "Password123", "@JohnDoe", "John"))
                .isInstanceOf(UsernameAlreadyExistsException.class);

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void alRegistrar_preservaCapitalizacionDisplayYNormalizaParaUnicidad() {
        when(userRepository.existsByEmail("john@udesa.edu.ar")).thenReturn(false);
        when(userRepository.existsByUsernameNormalized("@johndoe")).thenReturn(false);
        when(passwordEncoder.encode("Password123")).thenReturn("hash-simulado");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User resultado = userService.register("john@udesa.edu.ar", "Password123", "@JohnDoe", "John");

        // El display conserva la capitalización elegida...
        assertThat(resultado.getUsername()).isEqualTo("@JohnDoe");
        // ...pero la identidad se guarda normalizada en minúsculas
        assertThat(resultado.getUsernameNormalized()).isEqualTo("@johndoe");
    }
}