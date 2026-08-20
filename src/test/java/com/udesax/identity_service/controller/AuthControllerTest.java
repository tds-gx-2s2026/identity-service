package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.RegisterRequest;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock private UserService userService;
    @InjectMocks private AuthController authController;

    @Test
    void registrar_delegaTodosLosDatosAlServicioYRespondeCreated() {
        RegisterRequest request = new RegisterRequest(
                "ana@udesa.edu.ar", "Password123", "@ana", "Ana", true);

        var response = authController.register(request);

        verify(userService).register(
                "ana@udesa.edu.ar", "Password123", "@ana", "Ana", true);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void verificarEmail_delegaElTokenAlServicio() {
        var response = authController.verifyEmail("token-vigente");
        verify(userService).verifyEmail("token-vigente");
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
    }

    @Test
    void verificarEmailDesdeBrowser_delegaElTokenYDevuelveHtmlComprensible() {
        var response = authController.verifyEmailFromBrowser("token-vigente");

        verify(userService).verifyEmail("token-vigente");
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).contains("Email verificado correctamente");
    }
}
