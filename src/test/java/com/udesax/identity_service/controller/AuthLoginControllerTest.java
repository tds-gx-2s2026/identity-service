package com.udesax.identity_service.controller;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.dto.LoginRequest;
import com.udesax.identity_service.dto.RefreshRequest;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.AccountUnderReviewException;
import com.udesax.identity_service.exception.AdminAccessRequiredException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.PasswordAlreadyChangedException;
import com.udesax.identity_service.exception.PasswordChangeRequiredException;
import com.udesax.identity_service.exception.TemporaryPasswordExpiredException;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.JwtService;
import com.udesax.identity_service.service.TokenPair;
import com.udesax.identity_service.service.UserService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthLoginControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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
    void login_exitoso_devuelve200YTokens() throws Exception {
        when(authService.login("ana@udesa.edu.ar", "Password123"))
                .thenReturn(new TokenPair("access-jwt", "refresh-tok"));

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("ana@udesa.edu.ar", "Password123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-tok"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"));
    }

    @Test
    void login_credencialesInvalidas_devuelve401YMensajeGenerico() throws Exception {
        when(authService.login(anyString(), anyString())).thenThrow(new InvalidCredentialsException());

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("ana@udesa.edu.ar", "mala"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Credenciales inválidas"));
    }

    @Test
    void login_cuentaEnRevision_devuelve403ConCodigo() throws Exception {
        when(authService.login(anyString(), anyString())).thenThrow(new AccountUnderReviewException());

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("ana@udesa.edu.ar", "Password123"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_UNDER_REVIEW"))
                .andExpect(jsonPath("$.error").value("Tu cuenta está en revisión"));
    }

    @Test
    void login_cuentaSuspendida_devuelve403() throws Exception {
        when(authService.login(anyString(), anyString())).thenThrow(new AccountSuspendedException());

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("ana@udesa.edu.ar", "Password123"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Cuenta suspendida"));
    }

    @Test
    void login_emailNoVerificado_devuelveCodigoEstable() throws Exception {
        when(authService.login(anyString(), anyString())).thenThrow(new EmailNotVerifiedException());

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("ana@udesa.edu.ar", "Password123"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"))
                .andExpect(jsonPath("$.error").value("Revisá tu casilla de correo para validar tu cuenta."));
    }

    @Test
    void adminLogin_exitoso_devuelve200YTokens() throws Exception {
        when(authService.adminLogin("mod@udesa.edu.ar", "Password123"))
                .thenReturn(new TokenPair("access-jwt", "refresh-tok"));

        mockMvc.perform(post("/auth/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("mod@udesa.edu.ar", "Password123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-tok"));
    }

    @Test
    void adminLogin_usuarioRegular_devuelve403() throws Exception {
        when(authService.adminLogin(anyString(), anyString())).thenThrow(new AdminAccessRequiredException());

        mockMvc.perform(post("/auth/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("ana@udesa.edu.ar", "Password123"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Acceso restringido a administradores"));
    }

    @Test
    void adminLogin_credencialesInvalidas_devuelve401YMensajeGenerico() throws Exception {
        when(authService.adminLogin(anyString(), anyString())).thenThrow(new InvalidCredentialsException());

        mockMvc.perform(post("/auth/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("mod@udesa.edu.ar", "mala"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Credenciales inválidas"));
    }

    @Test
    void adminLogin_bloqueadaPorTresIntentos_devuelve423ConLockedUntil() throws Exception {
        Instant lockedUntil = Instant.now().plus(30, ChronoUnit.MINUTES);
        when(authService.adminLogin(anyString(), anyString())).thenThrow(new AccountLockedException(lockedUntil));

        mockMvc.perform(post("/auth/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("mod@udesa.edu.ar", "mala"))))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.lockedUntil").value(lockedUntil.toString()));
    }

    @Test
    void refresh_exitoso_devuelve200YTokens() throws Exception {
        when(authService.refresh("old-refresh")).thenReturn(new TokenPair("nuevo-access", "nuevo-refresh"));

        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest("old-refresh"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("nuevo-access"));
    }

    @Test
    void validate_devuelveContratoExactoSinCachear() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        when(authService.validate("access")).thenReturn(new AuthenticatedSession(userId, Role.MODERATOR, sessionId));

        mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Bearer access"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.sub").value(userId.toString()))
                .andExpect(jsonPath("$.role").value("MODERATOR"))
                .andExpect(jsonPath("$.sid").value(sessionId.toString()));
    }

    @Test
    void validate_sinBearerOMalformado_devuelveMismo401() throws Exception {
        mockMvc.perform(post("/auth/validate"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Token de acceso inválido"));

        mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Basic access"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Token de acceso inválido"));
    }

    @Test
    void validate_falloDePersistencia_devuelve503Generico() throws Exception {
        when(authService.validate("access")).thenThrow(new DataAccessResourceFailureException("detalle db"));

        mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Bearer access"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("Servicio de identidad no disponible"));
    }

    @Test
    void logout_revocaSesionActualYDevuelve204SinBody() throws Exception {
        mockMvc.perform(post("/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer access"))
                .andExpect(status().isNoContent())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(""));

        verify(authService).logout("access");
    }

    // --- contraseña temporal (#50) ---

    @Test
    void adminLogin_conTemporalPendiente_devuelve403ConCodigo() throws Exception {
        when(authService.adminLogin("mod@udesa.edu.ar", "Temporal1234abcd"))
                .thenThrow(new PasswordChangeRequiredException());

        mockMvc.perform(post("/auth/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("mod@udesa.edu.ar", "Temporal1234abcd"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"))
                .andExpect(jsonPath("$.error").value("Tenés que cambiar la contraseña temporal antes de ingresar."));
    }

    @Test
    void adminLogin_conTemporalVencida_devuelve403ConCodigo() throws Exception {
        when(authService.adminLogin("mod@udesa.edu.ar", "Temporal1234abcd"))
                .thenThrow(new TemporaryPasswordExpiredException());

        mockMvc.perform(post("/auth/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("mod@udesa.edu.ar", "Temporal1234abcd"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TEMPORARY_PASSWORD_EXPIRED"));
    }

    @Test
    void cambioDeTemporal_esAnonimoYDevuelveTokens() throws Exception {
        when(authService.changeTemporaryPassword(
                        "mod@udesa.edu.ar", "Temporal1234abcd", "NuevaClave123", "NuevaClave123"))
                .thenReturn(new TokenPair("access-jwt", "refresh-tok"));

        mockMvc.perform(post("/auth/admin/first-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"mod@udesa.edu.ar\",\"temporaryPassword\":\"Temporal1234abcd\","
                                + "\"newPassword\":\"NuevaClave123\",\"confirmNewPassword\":\"NuevaClave123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"));
    }

    @Test
    void cambioDeTemporal_yaCambiada_devuelve409() throws Exception {
        when(authService.changeTemporaryPassword(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new PasswordAlreadyChangedException());

        mockMvc.perform(post("/auth/admin/first-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"mod@udesa.edu.ar\",\"temporaryPassword\":\"Password123\","
                                + "\"newPassword\":\"NuevaClave123\",\"confirmNewPassword\":\"NuevaClave123\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void cambioDeTemporal_camposVacios_devuelve400() throws Exception {
        mockMvc.perform(post("/auth/admin/first-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"mod@udesa.edu.ar\"}"))
                .andExpect(status().isBadRequest());
    }
}
