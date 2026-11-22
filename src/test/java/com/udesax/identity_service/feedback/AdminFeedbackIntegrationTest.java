package com.udesax.identity_service.feedback;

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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Bandeja de feedback (#61) contra PostgreSQL real: la migración V16, los
 * UPDATE condicionales, el filtro de la bandeja y la conservación del reporte
 * cuando el autor se bloquea o se elimina (CA.3).
 */
@Tag("integration")
@SpringBootTest(properties = {"app.feedback.recipients="})
@AutoConfigureMockMvc
class AdminFeedbackIntegrationTest {

    private static final String PASSWORD = "Password123";

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> "integration-secret-that-is-definitely-at-least-32-bytes-000000");
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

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

    private User moderator;
    private User author;

    @BeforeEach
    void setUp() {
        clear();
        moderator = newUser("mod@udesa.edu.ar", "@moderador", Role.MODERATOR);
        author = newUser("ana@udesa.edu.ar", "@ana", Role.USER);
    }

    @AfterEach
    void tearDown() {
        clear();
    }

    @Test
    void elReporteDeLaAppLlegaALaBandejaComoNuevo() throws Exception {
        mvc.perform(post("/users/me/feedback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login(author))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                        {"content":"Se cierra al abrir el perfil","platform":"android","appVersion":"1.4.0"}
                        """))
                .andExpect(status().isCreated());

        mvc.perform(get("/admin/feedback").header(HttpHeaders.AUTHORIZATION, bearer(moderator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].content").value("Se cierra al abrir el perfil"))
                .andExpect(jsonPath("$.items[0].userId").value(author.getId().toString()))
                .andExpect(jsonPath("$.items[0].username").value("@ana"))
                .andExpect(jsonPath("$.items[0].platform").value("android"))
                .andExpect(jsonPath("$.items[0].appVersion").value("1.4.0"))
                .andExpect(jsonPath("$.items[0].status").value("NEW"));
    }

    @Test
    void leerLoDejaEnLaBandejaYResolverLoSacaPeroSeConservaEnResueltos() throws Exception {
        UUID older = insertReport(author.getId(), Instant.parse("2026-11-18T10:00:00Z"));
        UUID newer = insertReport(author.getId(), Instant.parse("2026-11-18T11:00:00Z"));
        String auth = bearer(moderator);

        mvc.perform(post("/admin/feedback/" + older + "/read").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ"));
        // Idempotente.
        mvc.perform(post("/admin/feedback/" + older + "/read").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk());
        assertThat(ids(auth, "OPEN")).containsExactly(newer.toString(), older.toString());

        mvc.perform(post("/admin/feedback/" + newer + "/resolve").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedBy").value(moderator.getId().toString()))
                // Resolver uno sin leer también lo deja leído.
                .andExpect(jsonPath("$.readAt").isNotEmpty());

        assertThat(ids(auth, "OPEN")).containsExactly(older.toString());
        assertThat(ids(auth, "RESOLVED")).containsExactly(newer.toString());
        assertThat(ids(auth, "ALL")).containsExactly(newer.toString(), older.toString());

        mvc.perform(post("/admin/feedback/" + newer + "/resolve").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isConflict());
        mvc.perform(post("/admin/feedback/" + newer + "/read").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isConflict());
        mvc.perform(post("/admin/feedback/" + UUID.randomUUID() + "/resolve").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isNotFound());
    }

    @Test
    void elReporteSeConservaSiElAutorSeBloqueaOSeElimina() throws Exception {
        UUID report = insertReport(author.getId(), Instant.parse("2026-11-18T10:00:00Z"));
        String auth = bearer(moderator);

        author.setStatus(AccountStatus.SUSPENDED);
        userRepository.saveAndFlush(author);
        mvc.perform(get("/admin/feedback").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(jsonPath("$.items[0].id").value(report.toString()))
                .andExpect(jsonPath("$.items[0].userStatus").value("SUSPENDED"));

        author.setStatus(AccountStatus.DELETED);
        userRepository.saveAndFlush(author);
        mvc.perform(get("/admin/feedback").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(jsonPath("$.items[0].id").value(report.toString()))
                .andExpect(jsonPath("$.items[0].userId").value(author.getId().toString()))
                .andExpect(jsonPath("$.items[0].userStatus").value("DELETED"))
                .andExpect(jsonPath("$.items[0].username").doesNotExist());
    }

    @Test
    void laBaseRechazaEstadoYFechasInconsistentes() {
        UUID report = insertReport(author.getId(), Instant.now());

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> jdbc.update("UPDATE feedback_reports SET status = 'RESOLVED' WHERE id = ?", report))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void unUsuarioComunNoVeLaBandeja() throws Exception {
        mvc.perform(get("/admin/feedback").header(HttpHeaders.AUTHORIZATION, "Bearer " + login(author)))
                .andExpect(status().isForbidden());
    }

    private List<String> ids(String auth, String filter) throws Exception {
        String body = mvc.perform(
                        get("/admin/feedback").param("status", filter).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.items[*].id");
    }

    private UUID insertReport(UUID userId, Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO feedback_reports (id, user_id, content, platform, app_version, created_at, next_attempt_at)"
                        + " VALUES (?, ?, 'Algo falló', 'ios', '1.0', ?, ?)",
                id,
                userId,
                java.sql.Timestamp.from(createdAt),
                java.sql.Timestamp.from(createdAt));
        return id;
    }

    private String bearer(User user) throws Exception {
        return "Bearer " + login(user);
    }

    private String login(User user) throws Exception {
        String path = user.getRole() == Role.USER ? "/auth/login" : "/auth/admin/login";
        String body = mvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private User newUser(String email, String username, Role role) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setUsernameNormalized(username.substring(1));
        user.setDisplayName(username.substring(1));
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        user.setTermsAccepted(true);
        return userRepository.saveAndFlush(user);
    }

    private void clear() {
        jdbc.update("DELETE FROM feedback_reports");
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
