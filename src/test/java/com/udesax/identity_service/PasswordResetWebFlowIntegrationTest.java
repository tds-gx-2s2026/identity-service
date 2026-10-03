package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.PasswordResetEmailSender;
import com.udesax.identity_service.service.SecurityNotificationSender;
import com.udesax.identity_service.service.TokenPair;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// Reseteo de contraseña desde el navegador (#234), de punta a punta contra
// PostgreSQL real: mail → página → formulario → login, respetando los CA de #10.
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class PasswordResetWebFlowIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuthSessionRepository authSessionRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    EmailVerificationTokenRepository emailVerificationTokenRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    AuthService authService;

    // Se captura el token que iría en el mail en vez de mandarlo por SMTP.
    @MockitoBean
    PasswordResetEmailSender passwordResetEmailSender;

    @MockitoBean
    SecurityNotificationSender notificationSender;

    @MockitoBean
    ImageStorage imageStorage;

    private User user;

    @BeforeEach
    void setUp() {
        clearDatabase();
        user = new User();
        user.setEmail("ana@udesa.edu.ar");
        user.setUsername("@ana");
        user.setUsernameNormalized("@ana");
        user.setPasswordHash(passwordEncoder.encode("Password123"));
        user.setRole(Role.USER);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        user = userRepository.saveAndFlush(user);
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void flujoWebCompleto_cambiaLaPasswordRevocaSesionesYElTokenNoSeReusa() throws Exception {
        TokenPair previousSession = authService.login("ana@udesa.edu.ar", "Password123");
        String token = requestResetToken();

        mockMvc.perform(get("/auth/reset-password").param("token", token))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith(MediaType.TEXT_HTML_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("name=\"token\" value=\"" + token + "\"")));

        mockMvc.perform(postForm(token, "NuevaPassword123", "NuevaPassword123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tu contraseña se actualizó")));

        // Login con la nueva contraseña; la vieja ya no sirve.
        login("NuevaPassword123")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
        login("Password123").andExpect(status().isUnauthorized());
        // La sesión previa al reseteo quedó revocada.
        mockMvc.perform(post("/auth/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + previousSession.accessToken()))
                .andExpect(status().isUnauthorized());

        // Un solo uso: el mismo link, en el GET y en el POST, da la página de error.
        mockMvc.perform(get("/auth/reset-password").param("token", token))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no es válido o ya fue utilizado")))
                .andExpect(content().string(containsString("Olvidé mi contraseña")));
        mockMvc.perform(postForm(token, "OtraPassword123", "OtraPassword123"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no es válido o ya fue utilizado")));
        assertThat(passwordEncoder.matches(
                        "NuevaPassword123",
                        userRepository.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    @Test
    void passwordDebilOConfirmacionDistinta_vuelvenAlFormularioSinConsumirElToken() throws Exception {
        String token = requestResetToken();

        mockMvc.perform(postForm(token, "debilita", "debilita"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("al menos 8 caracteres, una mayúscula y un número")))
                .andExpect(content().string(containsString("<form")));
        mockMvc.perform(postForm(token, "NuevaPassword123", "NuevaPassword124"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no coincide")))
                .andExpect(content().string(containsString("<form")));
        mockMvc.perform(postForm(token, "Password123", "Password123"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no puede ser igual a la actual")));

        // El token sigue sirviendo y la contraseña no cambió.
        User current = userRepository.findById(user.getId()).orElseThrow();
        assertThat(current.getPasswordResetToken()).isEqualTo(token);
        assertThat(passwordEncoder.matches("Password123", current.getPasswordHash()))
                .isTrue();
        mockMvc.perform(postForm(token, "NuevaPassword123", "NuevaPassword123")).andExpect(status().isOk());
    }

    @Test
    void tokenVencido_muestraPaginaDeErrorEnGetYPost() throws Exception {
        String token = requestResetToken();
        User current = userRepository.findById(user.getId()).orElseThrow();
        current.setPasswordResetTokenExpiresAt(Instant.now().minusSeconds(1));
        userRepository.saveAndFlush(current);

        mockMvc.perform(get("/auth/reset-password").param("token", token))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("expiró")))
                .andExpect(content().string(not(containsString("<form"))));
        mockMvc.perform(postForm(token, "NuevaPassword123", "NuevaPassword123"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("expiró")));
    }

    private String requestResetToken() throws Exception {
        mockMvc.perform(post("/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"ana@udesa.edu.ar\"}"))
                .andExpect(status().isOk());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(passwordResetEmailSender).sendResetLink(eq("ana@udesa.edu.ar"), token.capture());
        return token.getValue();
    }

    private ResultActions login(String password) throws Exception {
        return mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"ana@udesa.edu.ar\",\"password\":\"" + password + "\"}"));
    }

    private static MockHttpServletRequestBuilder postForm(String token, String newPassword, String confirmNewPassword) {
        return post("/auth/reset-password")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", token)
                .param("newPassword", newPassword)
                .param("confirmNewPassword", confirmNewPassword);
    }

    private void clearDatabase() {
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
