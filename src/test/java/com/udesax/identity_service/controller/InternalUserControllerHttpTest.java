package com.udesax.identity_service.controller;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

    @MockitoBean
    private UserService userService;

    @Test
    void getInternalUsersDevuelveIdEIsPrivate() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setPrivate(true);
        given(userService.activeUser(userId)).willReturn(user);

        mockMvc.perform(get("/internal/users/{id}", userId)
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId.toString()))
                .andExpect(jsonPath("$.isPrivate").value(true));
    }

    @Test
    void getInternalUsersDevuelveIsPrivateFalsePorDefecto() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        given(userService.activeUser(userId)).willReturn(user);

        mockMvc.perform(get("/internal/users/{id}", userId)
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate").value(false));
    }

    @Test
    void getInternalUsersConUsuarioInexistente_devuelveNotFound() throws Exception {
        UUID userId = UUID.randomUUID();
        given(userService.activeUser(userId)).willThrow(new UserNotFoundException());

        mockMvc.perform(get("/internal/users/{id}", userId)
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getInternalUsersConUsuarioSuspendido_devuelveForbidden() throws Exception {
        UUID userId = UUID.randomUUID();
        given(userService.activeUser(userId)).willThrow(new AccountSuspendedException());

        mockMvc.perform(get("/internal/users/{id}", userId)
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isForbidden());
    }

    @Test
    void getInternalUsersSinApiKey_devuelveUnauthorized() throws Exception {
        mockMvc.perform(get("/internal/users/{id}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getInternalUsersConApiKeyInvalida_devuelveUnauthorized() throws Exception {
        mockMvc.perform(get("/internal/users/{id}", UUID.randomUUID())
                        .header("X-Internal-Api-Key", "incorrecta"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getInternalProfileDevuelveLaProyeccionPublicaCompletaSinEmail() throws Exception {
        UUID userId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-08-01T12:00:00Z");
        User user = new User();
        user.setId(userId);
        user.setEmail("privado@udesa.edu.ar");
        user.setUsername("@ana");
        user.setDisplayName("Ana");
        user.setBio("Estudiante");
        user.setAvatarKey("avatars/ana.jpg");
        user.setHeaderKey("headers/ana.jpg");
        user.setCreatedAt(createdAt);
        user.setPrivate(true);
        given(userService.activeUser(userId)).willReturn(user);

        mockMvc.perform(get("/internal/users/{id}/profile", userId)
                        .header("X-Internal-Api-Key", "test-internal-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId.toString()))
                .andExpect(jsonPath("$.username").value("@ana"))
                .andExpect(jsonPath("$.displayName").value("Ana"))
                .andExpect(jsonPath("$.bio").value("Estudiante"))
                .andExpect(jsonPath("$.avatarUrl").isString())
                .andExpect(jsonPath("$.headerUrl").isString())
                .andExpect(jsonPath("$.createdAt").value(createdAt.toString()))
                .andExpect(jsonPath("$.isPrivate").value(true))
                .andExpect(jsonPath("$.email").doesNotExist());
    }
}
