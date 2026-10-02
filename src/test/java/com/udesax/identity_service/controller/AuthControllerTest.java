package com.udesax.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.udesax.identity_service.dto.RegisterRequest;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private UserService userService;

    @InjectMocks
    private AuthController authController;

    @Test
    void registrar_delegaTodosLosDatosAlServicioYRespondeCreated() {
        RegisterRequest request = new RegisterRequest("ana@udesa.edu.ar", "Password123", "@ana", "Ana", true);

        var response = authController.register(request);

        verify(userService).register("ana@udesa.edu.ar", "Password123", "@ana", "Ana", true);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void verificarEmail_delegaElTokenAlServicio() {
        var response = authController.verifyEmail("token-vigente");
        verify(userService).verifyEmail("token-vigente");
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
    }

    @Test
    void verifyEmailFromBrowser_conTokenValido_responde200ConHtmlYHeaders() {
        var response = authController.verifyEmailFromBrowser("token-vigente");
        verify(userService).verifyEmail("token-vigente");
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/html;charset=UTF-8");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getBody()).contains("Email verificado correctamente");
    }

    @Test
    void verifyEmailFromBrowser_conTokenInvalido_responde400ConHtmlYHeaders() {
        org.mockito.Mockito.doThrow(new com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException())
                .when(userService)
                .verifyEmail("invalido");

        var response = authController.verifyEmailFromBrowser("invalido");
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/html;charset=UTF-8");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getBody()).contains("El enlace no es válido o ya fue utilizado");
    }

    @Test
    void verifyEmailFromBrowser_conTokenExpirado_responde400ConHtmlYHeaders() {
        org.mockito.Mockito.doThrow(new com.udesax.identity_service.exception.EmailVerificationTokenExpiredException())
                .when(userService)
                .verifyEmail("expirado");

        var response = authController.verifyEmailFromBrowser("expirado");
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/html;charset=UTF-8");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getBody()).contains("El enlace de verificación expiró");
    }

    @Test
    void verifyEmailFromBrowser_sinToken_responde400ConHtmlYHeaders() {
        var response = authController.verifyEmailFromBrowser(null);
        org.mockito.Mockito.verifyNoInteractions(userService);
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/html;charset=UTF-8");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getBody()).contains("Enlace de verificación incompleto");
    }

    @Test
    void verifyEmailFromBrowser_conFallaDePersistencia_responde503ConHtmlYHeaders() {
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("db fail"))
                .when(userService)
                .verifyEmail("db-err");

        var response = authController.verifyEmailFromBrowser("db-err");
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/html;charset=UTF-8");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getBody()).contains("Servicio temporalmente no disponible");
    }
}
