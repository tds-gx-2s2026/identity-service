package com.udesax.identity_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.UserService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Slice de POST /internal/users/{id}/under-review (#133) y /review-cleared (#56); la persistencia la cubre el HTTP test. */
@WebMvcTest(controllers = InternalUserController.class, properties = "internal.api-key=test-service-key")
@Import(SecurityConfig.class)
class InternalUserControllerTest {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    UserService userService;

    // SecurityConfig lo pide para la cadena de usuario; estas rutas no lo usan.
    @MockitoBean
    AccessTokenValidationService validation;

    private final UUID userId = UUID.randomUUID();

    @Test
    void underReviewDelegaEnElServicioYRespondeNoContent() throws Exception {
        mvc.perform(post("/internal/users/{id}/under-review", userId).header("X-Internal-Api-Key", "test-service-key"))
                .andExpect(status().isNoContent());

        verify(userService).markUnderReview(userId);
    }

    @Test
    void underReviewConUsuarioInexistenteRespondeNotFound() throws Exception {
        doThrow(new UserNotFoundException()).when(userService).markUnderReview(userId);

        mvc.perform(post("/internal/users/{id}/under-review", userId).header("X-Internal-Api-Key", "test-service-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void underReviewSinApiKeyNoLlegaAlServicio() throws Exception {
        mvc.perform(post("/internal/users/{id}/under-review", userId)).andExpect(status().isUnauthorized());

        verify(userService, never()).markUnderReview(any());
    }

    @Test
    void reviewClearedDelegaEnElServicioYRespondeNoContent() throws Exception {
        mvc.perform(post("/internal/users/{id}/review-cleared", userId)
                        .header("X-Internal-Api-Key", "test-service-key"))
                .andExpect(status().isNoContent());

        verify(userService).clearReview(userId);
    }

    @Test
    void reviewClearedConUsuarioInexistenteRespondeNotFound() throws Exception {
        doThrow(new UserNotFoundException()).when(userService).clearReview(userId);

        mvc.perform(post("/internal/users/{id}/review-cleared", userId)
                        .header("X-Internal-Api-Key", "test-service-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void reviewClearedSinApiKeyNoLlegaAlServicio() throws Exception {
        mvc.perform(post("/internal/users/{id}/review-cleared", userId)).andExpect(status().isUnauthorized());

        verify(userService, never()).clearReview(any());
    }

    @Test
    void dmPreferencesDeUnaCuentaActivaNoPermiteMensajesDeCualquiera() throws Exception {
        when(userService.activeUser(userId)).thenReturn(new User());

        mvc.perform(get("/internal/users/{id}/dm-preferences", userId).header("X-Internal-Api-Key", "test-service-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowDmsFromAnyone").value(false));
    }

    @Test
    void dmPreferencesConCuentaSuspendidaRespondeNotFound() throws Exception {
        when(userService.activeUser(userId)).thenThrow(new AccountSuspendedException());

        mvc.perform(get("/internal/users/{id}/dm-preferences", userId).header("X-Internal-Api-Key", "test-service-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void dmPreferencesConCuentaInexistenteOEliminadaRespondeNotFound() throws Exception {
        when(userService.activeUser(userId)).thenThrow(new UserNotFoundException());

        mvc.perform(get("/internal/users/{id}/dm-preferences", userId).header("X-Internal-Api-Key", "test-service-key"))
                .andExpect(status().isNotFound());
    }

    @Test
    void dmPreferencesSinApiKeyNoLlegaAlServicio() throws Exception {
        mvc.perform(get("/internal/users/{id}/dm-preferences", userId)).andExpect(status().isUnauthorized());

        verify(userService, never()).activeUser(any());
    }
}
