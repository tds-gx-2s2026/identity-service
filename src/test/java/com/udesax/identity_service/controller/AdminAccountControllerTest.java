package com.udesax.identity_service.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AdminAccountConflictException;
import com.udesax.identity_service.exception.EmailDomainNotAllowedException;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AdminAccountService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.TemporaryCredential;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AdminAccountController.class)
@Import(SecurityConfig.class)
class AdminAccountControllerTest {

    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final String BODY =
            "{\"email\":\"mod@udesa.edu.ar\",\"username\":\"@mod\",\"displayName\":\"Mod\",\"role\":\"MODERATOR\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AdminAccountService adminAccountService;

    @MockitoBean
    AccessTokenValidationService accessTokenValidationService;

    @MockitoBean
    UserRepository userRepository;

    @Test
    void sinTokenDevuelve401() throws Exception {
        create(BODY).andExpect(status().isUnauthorized());
        verifyNoInteractions(adminAccountService);
    }

    @Test
    void moderadorRecibe403EnTodasLasRutasDeGestion() throws Exception {
        authenticatedAs(Role.MODERATOR);

        create(BODY).andExpect(status().isForbidden());
        mvc.perform(get("/admin/admins").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/admins/{id}/temporary-password", ADMIN_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminAccountService);
    }

    @Test
    void superadminCreaYRecibeLaTemporalUnaSolaVezSinCache() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(adminAccountService.create(ACTOR_ID, "mod@udesa.edu.ar", "@mod", "Mod", Role.MODERATOR))
                .thenReturn(new TemporaryCredential(pendingAdmin(), "Temporal1234abcd"));

        create(BODY)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.temporaryPassword").value("Temporal1234abcd"))
                .andExpect(jsonPath("$.temporaryPasswordExpiresAt").value("2026-10-02T12:00:00Z"))
                .andExpect(jsonPath("$.admin.id").value(ADMIN_ID.toString()))
                .andExpect(jsonPath("$.admin.role").value("MODERATOR"))
                .andExpect(jsonPath("$.admin.mustChangePassword").value(true))
                .andExpect(jsonPath("$.admin.passwordHash").doesNotExist());
    }

    @Test
    void rolInexistenteEs400SinLlegarAlServicio() throws Exception {
        authenticatedAs(Role.SUPERADMIN);

        create("{\"email\":\"a@udesa.edu.ar\",\"username\":\"@aaa\",\"displayName\":\"A\",\"role\":\"ROOT\"}")
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminAccountService);
    }

    @Test
    void emailEnUsoEs409() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(adminAccountService.create(any(), anyString(), anyString(), anyString(), any()))
                .thenThrow(new AdminAccountConflictException("Ya existe una cuenta con ese email"));

        create(BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Ya existe una cuenta con ese email"));
    }

    @Test
    void dominioNoAutorizadoEs400ConLosDominiosPermitidos() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(adminAccountService.create(any(), anyString(), anyString(), anyString(), any()))
                .thenThrow(new EmailDomainNotAllowedException(List.of("udesa.edu.ar")));

        create(BODY)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("udesa.edu.ar")));
    }

    @Test
    void listarDevuelveElEstadoDeCadaAdmin() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(adminAccountService.list(ACTOR_ID)).thenReturn(List.of(pendingAdmin()));

        mvc.perform(get("/admin/admins").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").value("mod@udesa.edu.ar"))
                .andExpect(jsonPath("$[0].mustChangePassword").value(true))
                .andExpect(jsonPath("$[0].temporaryPassword").doesNotExist());
    }

    @Test
    void regenerarDevuelveLaNuevaTemporalSinCache() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(adminAccountService.regenerate(eq(ACTOR_ID), eq(ADMIN_ID)))
                .thenReturn(new TemporaryCredential(pendingAdmin(), "Otra5678temporal"));

        mvc.perform(post("/admin/admins/{id}/temporary-password", ADMIN_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.temporaryPassword").value("Otra5678temporal"));
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post("/admin/admins")
                .header(HttpHeaders.AUTHORIZATION, "Bearer t")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void authenticatedAs(Role role) {
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(ACTOR_ID, role, UUID.randomUUID()));
    }

    private User pendingAdmin() {
        User user = new User();
        user.setId(ADMIN_ID);
        user.setEmail("mod@udesa.edu.ar");
        user.setUsername("@mod");
        user.setUsernameNormalized("@mod");
        user.setDisplayName("Mod");
        user.setRole(Role.MODERATOR);
        user.setStatus(AccountStatus.ACTIVE);
        user.setPasswordHash("hash");
        user.setMustChangePassword(true);
        user.setTemporaryPasswordExpiresAt(Instant.parse("2026-10-02T12:00:00Z"));
        return user;
    }
}
