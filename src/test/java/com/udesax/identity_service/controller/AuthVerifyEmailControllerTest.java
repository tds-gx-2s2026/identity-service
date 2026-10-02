package com.udesax.identity_service.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.JwtService;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthVerifyEmailControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AccessTokenValidationService accessTokenValidationService;

    @Test
    void getVerifyEmail_conTokenInvalidoOUsado_devuelve400YHtmlEnEspanolConInstrucciones() throws Exception {
        doThrow(new EmailVerificationTokenNotFoundException()).when(userService).verifyEmail("token-invalido");

        mockMvc.perform(get("/auth/verify-email").param("token", "token-invalido"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("<!doctype html>")))
                .andExpect(content().string(containsString("lang=\"es\"")))
                .andExpect(content().string(containsString("El enlace no es válido o ya fue utilizado")))
                .andExpect(content().string(containsString("iniciar sesión")))
                .andExpect(content().string(not(containsString("token-invalido"))))
                .andExpect(content().string(not(containsString("\"error\""))));

        verify(userService).verifyEmail("token-invalido");
    }

    @Test
    void getVerifyEmail_conTokenExpirado_devuelve400YHtmlEnEspanolConInstrucciones() throws Exception {
        doThrow(new EmailVerificationTokenExpiredException()).when(userService).verifyEmail("token-expirado");

        mockMvc.perform(get("/auth/verify-email").param("token", "token-expirado"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("<!doctype html>")))
                .andExpect(content().string(containsString("lang=\"es\"")))
                .andExpect(content().string(containsString("El enlace de verificación expiró")))
                .andExpect(content().string(containsString("solicitar un nuevo")))
                .andExpect(content().string(not(containsString("token-expirado"))))
                .andExpect(content().string(not(containsString("\"error\""))));

        verify(userService).verifyEmail("token-expirado");
    }

    @Test
    void getVerifyEmail_sinToken_devuelve400YHtmlEnEspanolConInstrucciones() throws Exception {
        mockMvc.perform(get("/auth/verify-email"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("<!doctype html>")))
                .andExpect(content().string(containsString("lang=\"es\"")))
                .andExpect(content().string(containsString("Enlace de verificación incompleto")))
                .andExpect(content().string(not(containsString("\"error\""))));

        verify(userService, never()).verifyEmail(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "   "})
    void getVerifyEmail_conTokenVacioOEspacios_devuelve400YHtmlEnEspanolConInstrucciones(String emptyToken)
            throws Exception {
        mockMvc.perform(get("/auth/verify-email").param("token", emptyToken))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("<!doctype html>")))
                .andExpect(content().string(containsString("lang=\"es\"")))
                .andExpect(content().string(containsString("Enlace de verificación incompleto")))
                .andExpect(content().string(not(containsString("\"error\""))));

        verify(userService, never()).verifyEmail(anyString());
    }

    @Test
    void getVerifyEmail_conFallaDePersistencia_devuelve503YHtmlEnEspanol() throws Exception {
        doThrow(new DataAccessResourceFailureException("db down"))
                .when(userService)
                .verifyEmail("token-db-down");

        mockMvc.perform(get("/auth/verify-email").param("token", "token-db-down"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("<!doctype html>")))
                .andExpect(content().string(containsString("lang=\"es\"")))
                .andExpect(content().string(containsString("Servicio temporalmente no disponible")))
                .andExpect(content().string(not(containsString("db down"))))
                .andExpect(content().string(not(containsString("\"error\""))));

        verify(userService).verifyEmail("token-db-down");
    }

    @Test
    void getVerifyEmail_exitoso_devuelve200YHtmlDeExitoConHeaders() throws Exception {
        mockMvc.perform(get("/auth/verify-email").param("token", "token-vigente"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("Email verificado correctamente")));

        verify(userService).verifyEmail("token-vigente");
    }

    @Test
    void postVerifyEmail_mantieneContratosJsonEnExitoYError() throws Exception {
        // Éxito: 200 con JSON message
        mockMvc.perform(post("/auth/verify-email").param("token", "token-vigente"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Email verificado correctamente"));

        // Error token no encontrado: 400 con JSON error
        doThrow(new EmailVerificationTokenNotFoundException()).when(userService).verifyEmail("token-invalido");

        mockMvc.perform(post("/auth/verify-email").param("token", "token-invalido"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("El token de verificación no es válido"));

        // Error token expirado: 400 con JSON error
        doThrow(new EmailVerificationTokenExpiredException()).when(userService).verifyEmail("token-expirado");

        mockMvc.perform(post("/auth/verify-email").param("token", "token-expirado"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("El token de verificación expiró; solicitá uno nuevo"));

        // Falla de persistencia: 503 con JSON error
        doThrow(new DataAccessResourceFailureException("db down"))
                .when(userService)
                .verifyEmail("token-db-down");

        mockMvc.perform(post("/auth/verify-email").param("token", "token-db-down"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("Servicio de identidad no disponible"));
    }
}
