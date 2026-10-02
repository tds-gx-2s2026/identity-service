package com.udesax.identity_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.dto.UserSearchPage;
import com.udesax.identity_service.dto.UserSearchResult;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.UserSearchService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(UserSearchController.class)
@Import(SecurityConfig.class)
class UserSearchControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserSearchService userSearchService;

    @MockitoBean
    private AccessTokenValidationService accessTokenValidationService;

    @MockitoBean
    private UserRepository userRepository;

    private void authenticated() {
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(UUID.randomUUID(), Role.USER, UUID.randomUUID()));
    }

    @Test
    void returnsResultsForAuthenticatedCaller() throws Exception {
        authenticated();
        when(userSearchService.search(any(UUID.class), eq("ana"), eq(null)))
                .thenReturn(new UserSearchPage(
                        List.of(new UserSearchResult(UUID.randomUUID(), "@ana", "Ana", "/media/x", false)), null));

        mvc.perform(get("/users/search").param("q", "ana").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].username").value("@ana"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    @Test
    void rejectsUnauthenticated() throws Exception {
        mvc.perform(get("/users/search").param("q", "ana")).andExpect(status().isUnauthorized());
    }

    @Test
    void passesTheAuthenticatedViewerToTheService() throws Exception {
        UUID viewer = UUID.randomUUID();
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(viewer, Role.USER, UUID.randomUUID()));
        when(userSearchService.search(eq(viewer), eq("ana"), eq(null))).thenReturn(new UserSearchPage(List.of(), null));

        mvc.perform(get("/users/search").param("q", "ana").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk());

        verify(userSearchService).search(eq(viewer), eq("ana"), eq(null));
    }

    @Test
    void returns503WhenSocialIsUnavailable() throws Exception {
        UUID viewer = UUID.randomUUID();
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(viewer, Role.USER, UUID.randomUUID()));
        when(userSearchService.search(any(), anyString(), any()))
                .thenThrow(
                        new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio social no disponible"));

        // El cuerpo se fija, no solo el status: si el handler pasara de getReason()
        // a getMessage(), el cliente recibiria '503 SERVICE_UNAVAILABLE "..."' y el
        // test seguiria verde. Mobile renderiza `error` tal cual.
        mvc.perform(get("/users/search").param("q", "ana").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("Servicio social no disponible"));
    }
}
