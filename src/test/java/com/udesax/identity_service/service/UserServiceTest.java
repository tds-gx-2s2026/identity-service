package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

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
}