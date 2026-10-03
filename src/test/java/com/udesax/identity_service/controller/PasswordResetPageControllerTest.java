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
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.NewPasswordSameAsCurrentException;
import com.udesax.identity_service.exception.PasswordResetTokenExpiredException;
import com.udesax.identity_service.exception.PasswordResetTokenNotFoundException;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.JwtService;
import com.udesax.identity_service.service.PasswordResetService;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// Incluye PasswordResetController para comprobar que el POST JSON de mobile
// sigue respondiendo JSON junto al nuevo POST form-urlencoded (#234).
@WebMvcTest({PasswordResetPageController.class, PasswordResetController.class})
@Import(SecurityConfig.class)
class PasswordResetPageControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PasswordResetService passwordResetService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AccessTokenValidationService accessTokenValidationService;

    private static ResultActions expectHtmlPage(ResultActions actions) throws Exception {
        return actions.andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(content().string(containsString("<!doctype html>")))
                .andExpect(content().string(containsString("lang=\"es\"")))
                .andExpect(content().string(not(containsString("\"error\""))));
    }

    @Test
    void getConTokenVigente_esAnonimoYMuestraElFormularioConElTokenOculto() throws Exception {
        expectHtmlPage(mockMvc.perform(get("/auth/reset-password").param("token", "token-vigente")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<form method=\"post\" action=\"reset-password\">")))
                .andExpect(content().string(containsString("name=\"token\" value=\"token-vigente\"")))
                .andExpect(content().string(containsString("name=\"newPassword\"")))
                .andExpect(content().string(containsString("name=\"confirmNewPassword\"")));

        verify(passwordResetService).validateResetToken("token-vigente");
    }

    @Test
    void getEscapaElTokenInterpoladoEnElHtml() throws Exception {
        String malicious = "\"><script>alert(1)</script>";

        expectHtmlPage(mockMvc.perform(get("/auth/reset-password").param("token", malicious)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<script>"))))
                .andExpect(content().string(containsString("&quot;&gt;&lt;script&gt;")));
    }

    @Test
    void getConTokenUsadoOInvalido_muestraErrorYComoPedirOtro() throws Exception {
        doThrow(new PasswordResetTokenNotFoundException())
                .when(passwordResetService)
                .validateResetToken("token-usado");

        expectHtmlPage(mockMvc.perform(get("/auth/reset-password").param("token", "token-usado")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no es válido o ya fue utilizado")))
                .andExpect(content().string(containsString("Olvidé mi contraseña")))
                .andExpect(content().string(not(containsString("<form"))))
                .andExpect(content().string(not(containsString("token-usado"))));
    }

    @Test
    void getConTokenVencido_muestraErrorYComoPedirOtro() throws Exception {
        doThrow(new PasswordResetTokenExpiredException())
                .when(passwordResetService)
                .validateResetToken("token-vencido");

        expectHtmlPage(mockMvc.perform(get("/auth/reset-password").param("token", "token-vencido")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("expiró")))
                .andExpect(content().string(containsString("Olvidé mi contraseña")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void getSinTokenOVacio_muestraEnlaceIncompleto(String token) throws Exception {
        expectHtmlPage(mockMvc.perform(get("/auth/reset-password").param("token", token)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Enlace incompleto")));
        expectHtmlPage(mockMvc.perform(get("/auth/reset-password")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Enlace incompleto")));

        verify(passwordResetService, never()).validateResetToken(anyString());
    }

    @Test
    void getConFallaDePersistencia_devuelve503SinFiltrarElError() throws Exception {
        doThrow(new DataAccessResourceFailureException("db down"))
                .when(passwordResetService)
                .validateResetToken("token-db");

        expectHtmlPage(mockMvc.perform(get("/auth/reset-password").param("token", "token-db")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(containsString("Servicio temporalmente no disponible")))
                .andExpect(content().string(not(containsString("db down"))));
    }

    @Test
    void postFormularioValido_reseteaYMuestraExito() throws Exception {
        expectHtmlPage(mockMvc.perform(postForm("token-vigente", "NuevaPassword123", "NuevaPassword123")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tu contraseña se actualizó")))
                .andExpect(content().string(containsString("iniciar sesión en la app")));

        verify(passwordResetService).resetPassword("token-vigente", "NuevaPassword123");
    }

    @Test
    void postFormularioConAcceptJson_igualRespondeHtml() throws Exception {
        expectHtmlPage(mockMvc.perform(postForm("token-vigente", "NuevaPassword123", "NuevaPassword123")
                        .accept(MediaType.APPLICATION_JSON)))
                .andExpect(status().isOk());
    }

    @Test
    void postConConfirmacionDistinta_vuelveAlFormularioSinResetear() throws Exception {
        expectHtmlPage(mockMvc.perform(postForm("token-vigente", "NuevaPassword123", "OtraPassword123")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("La confirmación de la nueva contraseña no coincide")))
                .andExpect(content().string(containsString("name=\"token\" value=\"token-vigente\"")));

        verify(passwordResetService, never()).resetPassword(anyString(), anyString());
    }

    @Test
    void postConCamposVacios_vuelveAlFormularioSinResetear() throws Exception {
        expectHtmlPage(mockMvc.perform(postForm("token-vigente", "", "")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Completá la nueva contraseña")));
        expectHtmlPage(mockMvc.perform(post("/auth/reset-password")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("token", "token-vigente")
                        .param("newPassword", "NuevaPassword123")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Completá la nueva contraseña")));

        verify(passwordResetService, never()).resetPassword(anyString(), anyString());
    }

    @Test
    void postSinToken_muestraEnlaceIncompleto() throws Exception {
        expectHtmlPage(mockMvc.perform(postForm(" ", "NuevaPassword123", "NuevaPassword123")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Enlace incompleto")));

        verify(passwordResetService, never()).resetPassword(anyString(), anyString());
    }

    @Test
    void postConPasswordDebil_vuelveAlFormularioConLaPolitica() throws Exception {
        doThrow(new InvalidPasswordException()).when(passwordResetService).resetPassword("token-vigente", "debil");

        expectHtmlPage(mockMvc.perform(postForm("token-vigente", "debil", "debil")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("al menos 8 caracteres, una mayúscula y un número")))
                .andExpect(content().string(containsString("<form")));
    }

    @Test
    void postConPasswordIgualALaActual_vuelveAlFormulario() throws Exception {
        doThrow(new NewPasswordSameAsCurrentException())
                .when(passwordResetService)
                .resetPassword("token-vigente", "Password123");

        expectHtmlPage(mockMvc.perform(postForm("token-vigente", "Password123", "Password123")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no puede ser igual a la actual")));
    }

    @Test
    void postConTokenUsado_muestraPaginaDeErrorSinFormulario() throws Exception {
        doThrow(new PasswordResetTokenNotFoundException())
                .when(passwordResetService)
                .resetPassword("token-usado", "NuevaPassword123");

        expectHtmlPage(mockMvc.perform(postForm("token-usado", "NuevaPassword123", "NuevaPassword123")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no es válido o ya fue utilizado")))
                .andExpect(content().string(not(containsString("<form"))));
    }

    @Test
    void postConTokenVencido_muestraPaginaDeError() throws Exception {
        doThrow(new PasswordResetTokenExpiredException())
                .when(passwordResetService)
                .resetPassword("token-vencido", "NuevaPassword123");

        expectHtmlPage(mockMvc.perform(postForm("token-vencido", "NuevaPassword123", "NuevaPassword123")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("expiró")));
    }

    @Test
    void postConFallaDePersistencia_devuelve503() throws Exception {
        doThrow(new DataAccessResourceFailureException("db down"))
                .when(passwordResetService)
                .resetPassword("token-db", "NuevaPassword123");

        expectHtmlPage(mockMvc.perform(postForm("token-db", "NuevaPassword123", "NuevaPassword123")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(not(containsString("db down"))));
    }

    @Test
    void postConErrorInesperado_loDelegaAlManejadorGlobal() throws Exception {
        doThrow(new IllegalStateException("inesperado"))
                .when(passwordResetService)
                .resetPassword("token-x", "NuevaPassword123");

        mockMvc.perform(postForm("token-x", "NuevaPassword123", "NuevaPassword123"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("inesperado"));
    }

    @Test
    void postJsonDeMobile_sigueRespondiendoJson() throws Exception {
        mockMvc.perform(post("/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                        {"token":"un-token","newPassword":"Password123","confirmNewPassword":"Password123"}
                        """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(jsonPath("$.message").value("Contraseña actualizada correctamente"));

        verify(passwordResetService).resetPassword("un-token", "Password123");
    }

    private static MockHttpServletRequestBuilder postForm(String token, String newPassword, String confirmNewPassword) {
        return post("/auth/reset-password")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", token)
                .param("newPassword", newPassword)
                .param("confirmNewPassword", confirmNewPassword);
    }
}
