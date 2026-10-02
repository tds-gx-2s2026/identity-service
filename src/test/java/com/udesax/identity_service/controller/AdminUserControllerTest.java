package com.udesax.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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
import com.udesax.identity_service.exception.AccountStatusConflictException;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.exception.AdminTargetNotFoundException;
import com.udesax.identity_service.exception.InvalidAdminExportFilterException;
import com.udesax.identity_service.exception.InvalidAdminLookupException;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AdminUserService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.UserCsvExporter;
import java.nio.charset.StandardCharsets;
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

@WebMvcTest(AdminUserController.class)
@Import({SecurityConfig.class, UserCsvExporter.class})
class AdminUserControllerTest {

    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AdminUserService adminUserService;

    @MockitoBean
    AccessTokenValidationService accessTokenValidationService;

    @MockitoBean
    UserRepository userRepository;

    @Test
    void sinTokenDevuelve401() throws Exception {
        suspend("{\"reason\":\"Spam\"}").andExpect(status().isUnauthorized());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void usuarioRegularRecibe403EnTodasLasRutasAdministrativas() throws Exception {
        authenticatedAs(Role.USER);

        suspend("{\"reason\":\"Spam\"}").andExpect(status().isForbidden());
        mvc.perform(post("/admin/users/{id}/reactivate", TARGET_ID).header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/users/lookup").param("q", "@ana").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void moderadorSuspendeYRecibeElEstadoResultante() throws Exception {
        authenticatedAs(Role.MODERATOR);
        User suspended = target(AccountStatus.SUSPENDED);
        suspended.setSuspensionReason("Spam");
        suspended.setSuspendedBy(ADMIN_ID);
        suspended.setSuspendedAt(Instant.parse("2026-09-27T12:00:00Z"));
        when(adminUserService.suspend(ADMIN_ID, TARGET_ID, "Spam")).thenReturn(suspended);

        suspend("{\"reason\":\"Spam\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(TARGET_ID.toString()))
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.suspensionReason").value("Spam"))
                .andExpect(jsonPath("$.suspendedBy").value(ADMIN_ID.toString()))
                .andExpect(jsonPath("$.suspendedAt").value("2026-09-27T12:00:00Z"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void superadminTambienPuedeSuspender() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(adminUserService.suspend(ADMIN_ID, TARGET_ID, "Spam")).thenReturn(target(AccountStatus.SUSPENDED));

        suspend("{\"reason\":\"Spam\"}").andExpect(status().isOk());
    }

    @Test
    void motivoAusenteVacioOEnBlancoDevuelve400SinLlamarAlServicio() throws Exception {
        authenticatedAs(Role.MODERATOR);

        suspend("{}").andExpect(status().isBadRequest());
        suspend("{\"reason\":\"\"}").andExpect(status().isBadRequest());
        suspend("{\"reason\":\"   \"}").andExpect(status().isBadRequest());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void motivoDeMasDe500CaracteresDevuelve400() throws Exception {
        authenticatedAs(Role.MODERATOR);

        suspend("{\"reason\":\"" + "x".repeat(501) + "\"}").andExpect(status().isBadRequest());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void reglaDeRolDevuelve403() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(adminUserService.suspend(any(), any(), anyString()))
                .thenThrow(new AdminActionForbiddenException("Un moderador solo puede suspender usuarios"));

        suspend("{\"reason\":\"Spam\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Un moderador solo puede suspender usuarios"));
    }

    @Test
    void cuentaYaSuspendidaDevuelve409() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(adminUserService.suspend(any(), any(), anyString()))
                .thenThrow(new AccountStatusConflictException("La cuenta ya está suspendida"));

        suspend("{\"reason\":\"Spam\"}").andExpect(status().isConflict());
    }

    @Test
    void objetivoInexistenteDevuelve404() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(adminUserService.suspend(any(), any(), anyString())).thenThrow(new AdminTargetNotFoundException());

        suspend("{\"reason\":\"Spam\"}").andExpect(status().isNotFound());
    }

    @Test
    void reactivarDevuelveLaCuentaActivaConLosDatosDeLaUltimaSuspension() throws Exception {
        authenticatedAs(Role.MODERATOR);
        User reactivated = target(AccountStatus.ACTIVE);
        reactivated.setSuspensionReason("Spam");
        when(adminUserService.reactivate(ADMIN_ID, TARGET_ID)).thenReturn(reactivated);

        mvc.perform(post("/admin/users/{id}/reactivate", TARGET_ID).header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.suspensionReason").value("Spam"));
    }

    @Test
    void busquedaExactaDevuelveElUsuarioConSuEstado() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(adminUserService.lookup("@ana")).thenReturn(target(AccountStatus.ACTIVE));

        mvc.perform(get("/admin/users/lookup").param("q", "@ana").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(TARGET_ID.toString()))
                .andExpect(jsonPath("$.username").value("@ana"))
                .andExpect(jsonPath("$.email").value("ana@udesa.edu.ar"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void busquedaSinCoincidenciaDevuelve404YVaciaDevuelve400() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(adminUserService.lookup("@nadie")).thenThrow(new AdminTargetNotFoundException());
        when(adminUserService.lookup("")).thenThrow(new InvalidAdminLookupException());

        mvc.perform(get("/admin/users/lookup").param("q", "@nadie").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/admin/users/lookup").param("q", "").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isBadRequest());
    }

    // --- exportacion CSV (#169) ---

    @Test
    void exportarSinTokenDevuelve401() throws Exception {
        mvc.perform(get("/admin/users/export")).andExpect(status().isUnauthorized());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void moderadorYUsuarioRegularRecibenForbiddenAlExportar() throws Exception {
        for (Role role : new Role[] {Role.MODERATOR, Role.USER}) {
            authenticatedAs(role);
            mvc.perform(get("/admin/users/export").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("Acceso denegado"));
        }
        verifyNoInteractions(adminUserService);
    }

    @Test
    void superadminDescargaElCsvComoAdjuntoSinCache() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        User user = target(AccountStatus.ACTIVE);
        user.setCreatedAt(Instant.parse("2026-08-13T15:04:05Z"));
        when(adminUserService.export(ADMIN_ID, "ana", "ACTIVE")).thenReturn(List.of(user));

        byte[] body = mvc.perform(get("/admin/users/export")
                        .param("q", "ana")
                        .param("status", "ACTIVE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"usuarios.csv\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        assertThat(new String(body, StandardCharsets.UTF_8))
                .startsWith("﻿\"ID\",\"Handle\",\"Email\",\"Estado\",\"Fecha de Registro\"\r\n")
                .contains("\"" + TARGET_ID + "\",\"'@ana\",\"ana@udesa.edu.ar\",\"ACTIVE\",\"2026-08-13T15:04:05Z\"");
    }

    @Test
    void filtroInvalidoAlExportarDevuelve400() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(adminUserService.export(ADMIN_ID, null, "DELETED")).thenThrow(new InvalidAdminExportFilterException());

        mvc.perform(get("/admin/users/export").param("status", "DELETED").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isBadRequest());
    }

    private ResultActions suspend(String body) throws Exception {
        return mvc.perform(post("/admin/users/{id}/suspend", TARGET_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer t")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void authenticatedAs(Role role) {
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(ADMIN_ID, role, UUID.randomUUID()));
    }

    private User target(AccountStatus status) {
        User user = new User();
        user.setId(TARGET_ID);
        user.setUsername("@ana");
        user.setUsernameNormalized("@ana");
        user.setEmail("ana@udesa.edu.ar");
        user.setDisplayName("Ana");
        user.setRole(Role.USER);
        user.setStatus(status);
        user.setPasswordHash("hash");
        return user;
    }
}
