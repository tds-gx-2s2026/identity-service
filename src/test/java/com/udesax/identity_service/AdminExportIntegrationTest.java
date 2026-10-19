package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.SecurityNotificationSender;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * #169: exportacion CSV de usuarios sobre HTTP y Postgres real. Cubre lo que el
 * mock del repositorio no puede: el filtro parcial sin mayusculas, el escape de
 * comodines de LIKE, la exclusion de cuentas eliminadas y el orden.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AdminExportIntegrationTest {

    private static final String PASSWORD = "Password123";

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> "integration-secret-that-is-definitely-at-least-32-bytes-000000");
        registry.add("internal.api-key", () -> "gateway-integration-key");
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
        superadmin = newUser("root@udesa.edu.ar", "@root", Role.SUPERADMIN, AccountStatus.ACTIVE);
        moderator = newUser("mod@udesa.edu.ar", "@moderador", Role.MODERATOR, AccountStatus.ACTIVE);
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void superadminExportaActivasSuspendidasYEnRevisionEnOrdenDeRegistroSinEliminadas() throws Exception {
        User ana = newUser("ana@udesa.edu.ar", "@ana", Role.USER, AccountStatus.ACTIVE);
        User beto = newUser("beto@udesa.edu.ar", "@beto", Role.USER, AccountStatus.SUSPENDED);
        User carla = newUser("carla@udesa.edu.ar", "@carla", Role.USER, AccountStatus.UNDER_REVIEW);
        newUser("borrada@udesa.edu.ar", "@borrada", Role.USER, AccountStatus.DELETED);

        String csv = export(get("/admin/users/export"), login(superadmin));

        assertThat(csv).startsWith("﻿\"ID\",\"Handle\",\"Email\",\"Estado\",\"Fecha de Registro\"\r\n");
        assertThat(csv).contains("\"" + ana.getId() + "\",\"'@ana\",\"ana@udesa.edu.ar\",\"ACTIVE\",\"");
        assertThat(csv).contains("\"" + beto.getId() + "\",\"'@beto\",\"beto@udesa.edu.ar\",\"SUSPENDED\",\"");
        assertThat(csv).contains("\"" + carla.getId() + "\",\"'@carla\",\"carla@udesa.edu.ar\",\"UNDER_REVIEW\",\"");
        assertThat(csv).doesNotContain("borrada");
        assertThat(csv)
                .containsSubsequence(
                        "root@udesa.edu.ar",
                        "mod@udesa.edu.ar",
                        "ana@udesa.edu.ar",
                        "beto@udesa.edu.ar",
                        "carla@udesa.edu.ar");
        // encabezado + superadmin + moderador + ana + beto + carla
        assertThat(csv.split("\r\n")).hasSize(6);
    }

    @Test
    void filtraPorTextoParcialSinMayusculasYPorEstado() throws Exception {
        newUser("ana@udesa.edu.ar", "@ana_perez", Role.USER, AccountStatus.ACTIVE);
        newUser("anabel@udesa.edu.ar", "@anabel", Role.USER, AccountStatus.SUSPENDED);
        newUser("juan@udesa.edu.ar", "@juanxperez", Role.USER, AccountStatus.ACTIVE);
        String token = login(superadmin);

        String byText = export(get("/admin/users/export").param("q", "ANA"), token);
        assertThat(byText).contains("ana@udesa.edu.ar", "anabel@udesa.edu.ar").doesNotContain("juan@");

        String byTextAndStatus =
                export(get("/admin/users/export").param("q", "ana").param("status", "SUSPENDED"), token);
        assertThat(byTextAndStatus).contains("anabel@udesa.edu.ar").doesNotContain("ana@udesa.edu.ar");

        // "_" es literal: no matchea "@juanxperez"
        String literalUnderscore = export(get("/admin/users/export").param("q", "_perez"), token);
        assertThat(literalUnderscore).contains("ana@udesa.edu.ar").doesNotContain("juan@");
    }

    @Test
    void moderadorRecibe403YEstadoEliminadoEsInvalido() throws Exception {
        mvc.perform(get("/admin/users/export").header(HttpHeaders.AUTHORIZATION, "Bearer " + login(moderator)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/users/export")
                        .param("status", "DELETED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login(superadmin)))
                .andExpect(status().isBadRequest());
    }

    private String export(MockHttpServletRequestBuilder request, String token) throws Exception {
        byte[] body = mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        return new String(body, StandardCharsets.UTF_8);
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/auth/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(body, "$.accessToken");
    }

    private User newUser(String email, String username, Role role, AccountStatus status) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setUsernameNormalized(username);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setStatus(status);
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
