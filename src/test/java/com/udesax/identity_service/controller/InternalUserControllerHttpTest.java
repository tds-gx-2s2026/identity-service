package com.udesax.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Tag("integration")
class InternalUserControllerHttpTest {

    @DynamicPropertySource
    static void internalApiKey(DynamicPropertyRegistry registry) {
        registry.add("internal.api-key", () -> "test-internal-key");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    private final List<UUID> persistedUserIds = new ArrayList<>();

    @AfterEach
    void cleanUsers() {
        userRepository.deleteAllById(persistedUserIds);
        persistedUserIds.clear();
    }

    @Test
    void getInternalUsersDevuelveIdEIsPrivate() throws Exception {
        User user = persistedUser(AccountStatus.ACTIVE, true);

        mockMvc.perform(get("/internal/users/{id}", user.getId()).header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.isPrivate").value(true));
    }

    @Test
    void getInternalUsersDevuelveIsPrivateFalsePorDefecto() throws Exception {
        User user = persistedUser(AccountStatus.ACTIVE, null);

        mockMvc.perform(get("/internal/users/{id}", user.getId()).header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate").value(false));
    }

    @Test
    void getInternalUsersConUsuarioInexistente_devuelveNotFound() throws Exception {
        UUID userId = UUID.randomUUID();

        mockMvc.perform(get("/internal/users/{id}", userId).header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @EnumSource(
            value = AccountStatus.class,
            names = {"SUSPENDED", "DELETED"})
    void getInternalUsersConUsuarioNoActivo_devuelveNotFound(AccountStatus status) throws Exception {
        User user = persistedUser(status, null);

        mockMvc.perform(get("/internal/users/{id}", user.getId()).header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getInternalUsersSinApiKey_devuelveUnauthorized() throws Exception {
        mockMvc.perform(get("/internal/users/{id}", UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void getInternalUsersConApiKeyInvalida_devuelveUnauthorized() throws Exception {
        mockMvc.perform(get("/internal/users/{id}", UUID.randomUUID()).header("X-Internal-Api-Key", "incorrecta"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getDmPreferencesDeUnaCuentaActivaNoPermiteMensajesDeCualquieraHastaQueExista81() throws Exception {
        User user = persistedUser(AccountStatus.ACTIVE, false);

        mockMvc.perform(get("/internal/users/{id}/dm-preferences", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowDmsFromAnyone").value(false))
                .andExpect(jsonPath("$.id").doesNotExist());
    }

    @ParameterizedTest
    @EnumSource(
            value = AccountStatus.class,
            names = {"SUSPENDED", "DELETED"})
    void getDmPreferencesConUsuarioNoActivo_devuelveNotFound(AccountStatus status) throws Exception {
        User user = persistedUser(status, null);

        mockMvc.perform(get("/internal/users/{id}/dm-preferences", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getDmPreferencesConUsuarioInexistente_devuelveNotFound() throws Exception {
        mockMvc.perform(get("/internal/users/{id}/dm-preferences", UUID.randomUUID())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getDmPreferencesSinApiKey_devuelveUnauthorized() throws Exception {
        mockMvc.perform(get("/internal/users/{id}/dm-preferences", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getInternalProfileDevuelveLaProyeccionPublicaCompletaSinEmail() throws Exception {
        User user = newUser(AccountStatus.ACTIVE, true);
        user.setDisplayName("Ana");
        user.setBio("Estudiante");
        user.setAvatarKey("avatars/ana.jpg");
        user.setHeaderKey("headers/ana.jpg");
        user = persist(user);
        Instant createdAt = user.getCreatedAt();

        mockMvc.perform(get("/internal/users/{id}/profile", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.username").value(user.getUsername()))
                .andExpect(jsonPath("$.displayName").value("Ana"))
                .andExpect(jsonPath("$.bio").value("Estudiante"))
                .andExpect(jsonPath("$.avatarUrl").isString())
                .andExpect(jsonPath("$.headerUrl").isString())
                .andExpect(jsonPath("$.createdAt").value(createdAt.toString()))
                .andExpect(jsonPath("$.isPrivate").value(true))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist())
                .andExpect(jsonPath("$.role").doesNotExist());
    }

    @Test
    void getInternalProfileConUsuarioInexistente_devuelveNotFound() throws Exception {
        mockMvc.perform(get("/internal/users/{id}/profile", UUID.randomUUID())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @EnumSource(
            value = AccountStatus.class,
            names = {"SUSPENDED", "DELETED"})
    void getInternalProfileConUsuarioNoActivo_devuelveNotFound(AccountStatus status) throws Exception {
        User user = persistedUser(status, null);

        mockMvc.perform(get("/internal/users/{id}/profile", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void postUnderReviewConCuentaActivaLaPasaARevision() throws Exception {
        User user = persistedUser(AccountStatus.ACTIVE, null);

        mockMvc.perform(post("/internal/users/{id}/under-review", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.UNDER_REVIEW);
        mockMvc.perform(get("/internal/users/{id}", user.getId()).header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @EnumSource(
            value = AccountStatus.class,
            names = {"UNDER_REVIEW", "SUSPENDED"})
    void postUnderReviewEsIdempotenteYNoPisaUnEstadoMasFuerte(AccountStatus status) throws Exception {
        User user = persistedUser(status, null);

        mockMvc.perform(post("/internal/users/{id}/under-review", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(status);
    }

    @ParameterizedTest
    @EnumSource(
            value = Role.class,
            names = {"MODERATOR", "SUPERADMIN"})
    void postUnderReviewConAdministradorRespondeNoContentSinCambios(Role role) throws Exception {
        User admin = newUser(AccountStatus.ACTIVE, null);
        admin.setRole(role);
        admin = persist(admin);

        mockMvc.perform(post("/internal/users/{id}/under-review", admin.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(admin.getId()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void postUnderReviewConUsuarioInexistente_devuelveNotFound() throws Exception {
        mockMvc.perform(post("/internal/users/{id}/under-review", UUID.randomUUID())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void postReviewClearedConCuentaEnRevisionLaReactiva() throws Exception {
        User user = persistedUser(AccountStatus.UNDER_REVIEW, null);

        mockMvc.perform(post("/internal/users/{id}/review-cleared", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }

    @ParameterizedTest
    @EnumSource(
            value = AccountStatus.class,
            names = {"ACTIVE", "SUSPENDED", "DELETED"})
    void postReviewClearedEsNoOpEnOtrosEstados(AccountStatus status) throws Exception {
        User user = persistedUser(status, null);

        mockMvc.perform(post("/internal/users/{id}/review-cleared", user.getId())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(status);
    }

    @Test
    void postReviewClearedConUsuarioInexistente_devuelveNotFound() throws Exception {
        mockMvc.perform(post("/internal/users/{id}/review-cleared", UUID.randomUUID())
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void postReviewClearedSinApiKey_devuelveUnauthorized() throws Exception {
        mockMvc.perform(post("/internal/users/{id}/review-cleared", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void postUnderReviewSinApiKey_devuelveUnauthorized() throws Exception {
        mockMvc.perform(post("/internal/users/{id}/under-review", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    private User persistedUser(AccountStatus status, Boolean isPrivate) {
        return persist(newUser(status, isPrivate));
    }

    private User newUser(AccountStatus status, Boolean isPrivate) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        User user = new User();
        user.setEmail("privacy-" + unique + "@udesa.edu.ar");
        user.setPasswordHash("not-used-by-this-test");
        user.setUsername("@p" + unique);
        user.setUsernameNormalized("@p" + unique);
        user.setStatus(status);
        if (isPrivate != null) {
            user.setPrivate(isPrivate);
        }
        return user;
    }

    private User persist(User user) {
        User saved = userRepository.saveAndFlush(user);
        persistedUserIds.add(saved.getId());
        return saved;
    }
}
