package com.udesax.identity_service.controller;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.dto.AdminAuditItem;
import com.udesax.identity_service.dto.AdminAuditPage;
import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AdminAuditService;
import com.udesax.identity_service.service.AuthenticatedSession;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AdminAuditController.class)
@Import(SecurityConfig.class)
class AdminAuditControllerTest {

    private static final UUID ACTOR_ID = UUID.randomUUID();

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AdminAuditService auditService;

    @MockitoBean
    AccessTokenValidationService accessTokenValidationService;

    @Test
    void sinSesionDevuelve401() throws Exception {
        mvc.perform(get("/admin/audit-logs")).andExpect(status().isUnauthorized());
        verifyNoInteractions(auditService);
    }

    @Test
    void paginaPorDefectoEsCeroYDevuelveElContratoSinCache() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        UUID target = UUID.randomUUID();
        when(auditService.list(ACTOR_ID, 0))
                .thenReturn(new AdminAuditPage(
                        List.of(new AdminAuditItem(
                                42L,
                                Instant.parse("2026-10-17T18:03:11.482Z"),
                                ACTOR_ID,
                                "mod@udesa.edu.ar",
                                AdminAuditAction.BLOQUEO_USUARIO,
                                target,
                                "@ana",
                                "&lt;b&gt;Spam&lt;/b&gt;")),
                        0,
                        20,
                        1,
                        1));

        mvc.perform(get("/admin/audit-logs").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.items[0].id").value(42))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-10-17T18:03:11.482Z"))
                .andExpect(jsonPath("$.items[0].actorId").value(ACTOR_ID.toString()))
                .andExpect(jsonPath("$.items[0].actorEmail").value("mod@udesa.edu.ar"))
                .andExpect(jsonPath("$.items[0].action").value("BLOQUEO_USUARIO"))
                .andExpect(jsonPath("$.items[0].targetUserId").value(target.toString()))
                .andExpect(jsonPath("$.items[0].targetUsername").value("@ana"))
                .andExpect(jsonPath("$.items[0].detail").value("&lt;b&gt;Spam&lt;/b&gt;"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void paginaExplicitaLlegaAlServicio() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(auditService.list(ACTOR_ID, 2)).thenReturn(new AdminAuditPage(List.of(), 2, 20, 0, 0));

        mvc.perform(get("/admin/audit-logs").param("page", "2").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2));
        verify(auditService).list(ACTOR_ID, 2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "100000", "abc", "1.5", "2147483648", "0x10", "#10", "1 2", "+3", " 3", "١"})
    void paginaInvalidaDevuelve400SinConsultar(String page) throws Exception {
        authenticatedAs(Role.SUPERADMIN);

        mvc.perform(get("/admin/audit-logs").param("page", page).header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation failure"));
        verifyNoInteractions(auditService);
    }

    @Test
    void paginaVaciaDevuelvePaginaCero() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(auditService.list(ACTOR_ID, 0)).thenReturn(new AdminAuditPage(List.of(), 0, 20, 0, 0));

        mvc.perform(get("/admin/audit-logs").param("page", "").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0));
        verify(auditService).list(ACTOR_ID, 0);
    }

    @Test
    void fallaDePersistenciaDevuelve503SinDetallesInternos() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(auditService.list(ACTOR_ID, 0)).thenThrow(new DataAccessResourceFailureException("detalle interno"));

        mvc.perform(get("/admin/audit-logs").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("Servicio de identidad no disponible"));
    }

    @Test
    void fallaAlValidarLaSesionRechazaSinLlegarAlServicio() throws Exception {
        when(accessTokenValidationService.validate(anyString()))
                .thenThrow(new DataAccessResourceFailureException("base no disponible"));

        // Como en el resto de las rutas: si el filtro JWT no puede validar, el request queda anónimo.
        mvc.perform(get("/admin/audit-logs").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(auditService);
    }

    @Test
    void actorRechazadoPorElServicioDevuelve403() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(auditService.list(ACTOR_ID, 0)).thenThrow(new AdminActionForbiddenException("Sin permiso"));

        mvc.perform(get("/admin/audit-logs").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({
        "USER, /admin/audit-logs",
        "USER, /admin/audit-logs/42",
        "MODERATOR, /admin/audit-logs",
        "MODERATOR, /admin/audit-logs/42"
    })
    void springSecurityRechazaUserYModeratorAntesDelController(Role role, String path) throws Exception {
        authenticatedAs(role);

        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer t")).andExpect(status().isForbidden());
        verifyNoInteractions(auditService);
    }

    private void authenticatedAs(Role role) {
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(ACTOR_ID, role, UUID.randomUUID()));
    }
}
