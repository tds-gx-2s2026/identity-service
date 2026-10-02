package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.SecurityNotificationSender;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * #50: alta de administradores de punta a punta sobre HTTP y Postgres real
 * (incluye la migración V10). Recorre CA.1 a CA.4 con el contrato público.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AdminAccountIntegrationTest {

    private static final String PASSWORD = "Password123";
    private static final String NEW_PASSWORD = "NuevaClave123";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> "integration-secret-that-is-definitely-at-least-32-bytes-000000");
        registry.add("app.admin.allowed-email-domains", () -> "udesa.edu.ar");
    }

    @Autowired
    MockMvc mvc;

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

    @MockitoBean
    SecurityNotificationSender notificationSender;

    @MockitoBean
    ImageStorage imageStorage;

    private User superadmin;
    private User moderator;

    @BeforeEach
    void setUp() {
        clearDatabase();
        superadmin = newUser("jefa@udesa.edu.ar", "@jefa", Role.SUPERADMIN);
        moderator = newUser("mod@udesa.edu.ar", "@moderador", Role.MODERATOR);
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void altaCambioObligatorioEIngresoConLaNuevaContrasena() throws Exception {
        String token = adminLogin(superadmin.getEmail(), PASSWORD);

        String body = createAdmin(token, "nuevo@udesa.edu.ar", "@nuevo_mod", "MODERATOR")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.admin.mustChangePassword").value(true))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String temporary = JsonPath.read(body, "$.temporaryPassword");

        // CA.1: con la temporal no hay tokens, ni por el login admin ni por el de la app
        login("/auth/admin/login", "nuevo@udesa.edu.ar", temporary)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        login("/auth/login", "nuevo@udesa.edu.ar", temporary)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        firstPassword("nuevo@udesa.edu.ar", temporary, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        login("/auth/admin/login", "nuevo@udesa.edu.ar", NEW_PASSWORD).andExpect(status().isOk());
        login("/auth/admin/login", "nuevo@udesa.edu.ar", temporary).andExpect(status().isUnauthorized());
        // Ya no hay temporal pendiente que regenerar.
        User created = userRepository.findByEmail("nuevo@udesa.edu.ar").orElseThrow();
        regenerate(token, created).andExpect(status().isConflict());
    }

    @Test
    void moderadorNoGestionaAdministradores() throws Exception {
        String token = adminLogin(moderator.getEmail(), PASSWORD);

        createAdmin(token, "otro@udesa.edu.ar", "@otro_mod", "MODERATOR").andExpect(status().isForbidden());
        mvc.perform(get("/admin/admins").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        assertThat(userRepository.findByEmail("otro@udesa.edu.ar")).isEmpty();
    }

    @Test
    void temporalVencidaSeRegeneraYVuelveAServir() throws Exception {
        String token = adminLogin(superadmin.getEmail(), PASSWORD);
        String first = JsonPath.read(
                createAdmin(token, "tarde@udesa.edu.ar", "@tarde", "MODERATOR")
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.temporaryPassword");
        User pending = userRepository.findByEmail("tarde@udesa.edu.ar").orElseThrow();
        pending.setTemporaryPasswordExpiresAt(Instant.now().minusSeconds(60));
        userRepository.saveAndFlush(pending);

        // CA.3: vencida no sirve ni para entrar ni para cambiarla
        login("/auth/admin/login", "tarde@udesa.edu.ar", first)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TEMPORARY_PASSWORD_EXPIRED"));
        firstPassword("tarde@udesa.edu.ar", first, NEW_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TEMPORARY_PASSWORD_EXPIRED"));

        String second = JsonPath.read(
                regenerate(token, pending)
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.temporaryPassword");

        assertThat(second).isNotEqualTo(first);
        firstPassword("tarde@udesa.edu.ar", second, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void dominioNoAutorizadoYEmailExistenteSeRechazan() throws Exception {
        String token = adminLogin(superadmin.getEmail(), PASSWORD);
        newUser("ana@udesa.edu.ar", "@ana", Role.USER);

        // CA.4 con la restricción configurada en udesa.edu.ar
        createAdmin(token, "ana@gmail.com", "@ana_gmail", "MODERATOR").andExpect(status().isBadRequest());
        // D3: un usuario común no se promueve
        createAdmin(token, "ana@udesa.edu.ar", "@ana_mod", "MODERATOR").andExpect(status().isConflict());
        assertThat(userRepository.findByEmail("ana@udesa.edu.ar").orElseThrow().getRole())
                .isEqualTo(Role.USER);
    }

    @Test
    void elListadoMuestraLosAdminsYNoLosUsuarios() throws Exception {
        String token = adminLogin(superadmin.getEmail(), PASSWORD);
        newUser("ana@udesa.edu.ar", "@ana", Role.USER);

        mvc.perform(get("/admin/admins").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].email").value("jefa@udesa.edu.ar"))
                .andExpect(jsonPath("$[1].email").value("mod@udesa.edu.ar"));
    }

    private String adminLogin(String email, String password) throws Exception {
        String body = login("/auth/admin/login", email, password)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private ResultActions login(String path, String identifier, String password) throws Exception {
        return mvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + identifier + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions firstPassword(String identifier, String temporary, String newPassword) throws Exception {
        return mvc.perform(post("/auth/admin/first-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + identifier + "\",\"temporaryPassword\":\"" + temporary
                        + "\",\"newPassword\":\"" + newPassword + "\",\"confirmNewPassword\":\"" + newPassword
                        + "\"}"));
    }

    private ResultActions createAdmin(String token, String email, String username, String role) throws Exception {
        return mvc.perform(post("/admin/admins")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"username\":\"" + username
                        + "\",\"displayName\":\"Nuevo\",\"role\":\"" + role + "\"}"));
    }

    private ResultActions regenerate(String token, User admin) throws Exception {
        return mvc.perform(post("/admin/admins/{id}/temporary-password", admin.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private User newUser(String email, String username, Role role) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setUsernameNormalized(username);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        return userRepository.saveAndFlush(user);
    }

    private void clearDatabase() {
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
