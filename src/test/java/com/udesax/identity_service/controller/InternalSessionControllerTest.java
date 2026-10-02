package com.udesax.identity_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.service.AccessTokenIdentity;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthenticatedSession;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = InternalSessionController.class, properties = "internal.api-key=test-service-key")
@Import(SecurityConfig.class)
class InternalSessionControllerTest {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    AccessTokenValidationService validation;

    private final UUID sub = UUID.randomUUID();
    private final UUID sid = UUID.randomUUID();

    private String body() {
        return "{\"sub\":\"" + sub + "\",\"sid\":\"" + sid + "\"}";
    }

    @Test
    void returnsCurrentStateWithoutParsingJWT() throws Exception {
        when(validation.validateState(new AccessTokenIdentity(sub, sid)))
                .thenReturn(new AuthenticatedSession(sub, Role.MODERATOR, sid));
        mvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "test-service-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.role").value("MODERATOR"))
                .andExpect(jsonPath("$.sub").value(sub.toString()))
                .andExpect(jsonPath("$.sid").value(sid.toString()));
        verify(validation, never()).validate(any());
    }

    @Test
    void invalidUserStateIsNotAServiceAuthenticationError() throws Exception {
        when(validation.validateState(any())).thenThrow(new InvalidAccessTokenException());
        mvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "test-service-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"active\":false}"));
    }

    @Test
    void persistenceFailureIs503() throws Exception {
        when(validation.validateState(any())).thenThrow(new DataAccessResourceFailureException("private detail"));
        mvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "test-service-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void rejectsMissingAndIncorrectServiceCredentials() throws Exception {
        for (String key : new String[] {"", "wrong"}) {
            mvc.perform(post("/internal/auth/session-state")
                            .header("X-Internal-Api-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body()))
                    .andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(validation);
    }

    @Test
    void requiresBothIdentifiers() throws Exception {
        mvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "test-service-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(validation);
    }
}
