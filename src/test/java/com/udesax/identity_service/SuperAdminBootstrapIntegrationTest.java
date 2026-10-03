package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.udesax.identity_service.service.SuperAdminBootstrap;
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
 * #66: el bootstrap deja un SUPERADMIN que entra al backoffice y, desde ahí, da de
 * alta moderadores con el flujo de #50. Corre sobre Postgres real.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class SuperAdminBootstrapIntegrationTest {

    private static final String EMAIL = "root@udesa.edu.ar";
    private static final String PASSWORD = "Bootstrap123";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> "integration-secret-that-is-definitely-at-least-32-bytes-000000");
        registry.add("app.admin.bootstrap.email", () -> EMAIL);
        registry.add("app.admin.bootstrap.username", () -> "@root_admin");
        registry.add("app.admin.bootstrap.display-name", () -> "Root Admin");
        registry.add("app.admin.bootstrap.password", () -> PASSWORD);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    SuperAdminBootstrap bootstrap;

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

    @BeforeEach
    void setUp() {
        // El contexto ya corrió el bootstrap al arrancar; cada test parte de una base vacía.
        clearDatabase();
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void elSuperadminDelBootstrapEntraYDaDeAltaUnModerador() throws Exception {
        bootstrap.run(null);

        String token = adminLogin(EMAIL, PASSWORD);
        createModerator(token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.admin.role").value("MODERATOR"));
        assertThat(userRepository.findByEmail("mod@udesa.edu.ar")).isPresent();
    }

    @Test
    void reiniciarNoDuplicaNiPisaLaContrasena() throws Exception {
        bootstrap.run(null);
        User root = userRepository.findByEmail(EMAIL).orElseThrow();
        root.setPasswordHash(passwordEncoder.encode("CambiadaPorElAdmin1"));
        userRepository.saveAndFlush(root);

        bootstrap.run(null);

        assertThat(userRepository.count()).isEqualTo(1);
        login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
        login(EMAIL, "CambiadaPorElAdmin1").andExpect(status().isOk());
    }

    @Test
    void conUnSuperadminExistenteNoCreaOtro() throws Exception {
        User existing = new User();
        existing.setEmail("jefa@udesa.edu.ar");
        existing.setUsername("@jefa");
        existing.setUsernameNormalized("@jefa");
        existing.setPasswordHash(passwordEncoder.encode(PASSWORD));
        existing.setRole(Role.SUPERADMIN);
        existing.setStatus(AccountStatus.ACTIVE);
        existing.setEmailVerified(true);
        userRepository.saveAndFlush(existing);

        bootstrap.run(null);

        assertThat(userRepository.findByEmail(EMAIL)).isEmpty();
    }

    private String adminLogin(String email, String password) throws Exception {
        String body = login(email, password)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private ResultActions login(String identifier, String password) throws Exception {
        return mvc.perform(post("/auth/admin/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + identifier + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions createModerator(String token) throws Exception {
        return mvc.perform(post("/admin/admins")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"mod@udesa.edu.ar\",\"username\":\"@moderador\""
                        + ",\"displayName\":\"Moderador\",\"role\":\"MODERATOR\"}"));
    }

    private void clearDatabase() {
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
