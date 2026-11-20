package com.udesax.identity_service.feedback;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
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
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthenticatedSession;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(AdminFeedbackController.class)
@Import(SecurityConfig.class)
class AdminFeedbackControllerTest {

    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID FEEDBACK_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AdminFeedbackService service;

    @MockitoBean
    AccessTokenValidationService accessTokenValidationService;

    @Test
    void sinSesionDevuelve401() throws Exception {
        mvc.perform(get("/admin/feedback")).andExpect(status().isUnauthorized());
        mvc.perform(post("/admin/feedback/" + FEEDBACK_ID + "/resolve")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void usuarioComunRecibe403SinLlegarAlServicio() throws Exception {
        authenticatedAs(Role.USER);

        mvc.perform(get("/admin/feedback").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/feedback/" + FEEDBACK_ID + "/read").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void bandejaPorDefectoEsOpenPaginaCeroSinCacheYConElContrato() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(service.list(ACTOR_ID, FeedbackInboxFilter.OPEN, 0))
                .thenReturn(new AdminFeedbackPage(List.of(item(FeedbackStatus.NEW)), 0, 20, 1, 1));

        mvc.perform(get("/admin/feedback").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.items[0].id").value(FEEDBACK_ID.toString()))
                .andExpect(jsonPath("$.items[0].userId").value(AUTHOR_ID.toString()))
                .andExpect(jsonPath("$.items[0].username").value("@ana"))
                .andExpect(jsonPath("$.items[0].userStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.items[0].content").value("Se cierra la app"))
                .andExpect(jsonPath("$.items[0].platform").value("android"))
                .andExpect(jsonPath("$.items[0].appVersion").value("1.4.0"))
                .andExpect(jsonPath("$.items[0].status").value("NEW"))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-11-18T15:30:00Z"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void filtroYPaginaExplicitosLleganAlServicio() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(service.list(ACTOR_ID, FeedbackInboxFilter.RESOLVED, 3))
                .thenReturn(new AdminFeedbackPage(List.of(), 3, 20, 0, 0));

        mvc.perform(get("/admin/feedback")
                        .param("status", "RESOLVED")
                        .param("page", "3")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk());
        verify(service).list(ACTOR_ID, FeedbackInboxFilter.RESOLVED, 3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=open", "status=OTRO", "page=-1", "page=abc", "page=100000"})
    void parametrosInvalidosDevuelven400SinConsultar(String query) throws Exception {
        authenticatedAs(Role.MODERATOR);
        String[] pair = query.split("=");

        mvc.perform(get("/admin/feedback").param(pair[0], pair[1]).header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void marcarLeidoDevuelveElReporteActualizado() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(service.markRead(ACTOR_ID, FEEDBACK_ID)).thenReturn(item(FeedbackStatus.READ));

        mvc.perform(post("/admin/feedback/" + FEEDBACK_ID + "/read").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READ"));
    }

    @Test
    void resolverYaResueltoDevuelve409ConMensaje() throws Exception {
        authenticatedAs(Role.SUPERADMIN);
        when(service.resolve(ACTOR_ID, FEEDBACK_ID))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "El reporte ya está resuelto"));

        mvc.perform(post("/admin/feedback/" + FEEDBACK_ID + "/resolve").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("El reporte ya está resuelto"));
    }

    @Test
    void reporteInexistenteDevuelve404YIdInvalido400() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(service.resolve(ACTOR_ID, FEEDBACK_ID)).thenThrow(new FeedbackNotFoundException());

        mvc.perform(post("/admin/feedback/" + FEEDBACK_ID + "/resolve").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("No se encontró el reporte"));
        mvc.perform(post("/admin/feedback/no-es-uuid/resolve").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void actorRechazadoPorElServicioDevuelve403() throws Exception {
        authenticatedAs(Role.MODERATOR);
        when(service.list(ACTOR_ID, FeedbackInboxFilter.OPEN, 0))
                .thenThrow(new AdminActionForbiddenException("Sin permiso"));

        mvc.perform(get("/admin/feedback").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isForbidden());
    }

    private void authenticatedAs(Role role) {
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(ACTOR_ID, role, UUID.randomUUID()));
    }

    private static AdminFeedbackItem item(FeedbackStatus status) {
        Instant created = Instant.parse("2026-11-18T15:30:00Z");
        return new AdminFeedbackItem(
                FEEDBACK_ID,
                AUTHOR_ID,
                "@ana",
                AccountStatus.ACTIVE,
                "Se cierra la app",
                "android",
                "1.4.0",
                status,
                created,
                status == FeedbackStatus.NEW ? null : created,
                null,
                null);
    }
}
