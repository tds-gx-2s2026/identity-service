package com.udesax.identity_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.UserService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Slice unitario de POST /internal/users/by-usernames (udesa-x#108): delegación al servicio y
 * proyección mínima {id, username}. La cadena completa con Postgres la cubre el integration test.
 */
@WebMvcTest(controllers = InternalUsernameLookupController.class, properties = "internal.api-key=test-service-key")
@Import(SecurityConfig.class)
class InternalUsernameLookupControllerTest {

    private static final String PATH = "/internal/users/by-usernames";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    UserService userService;

    // SecurityConfig lo pide para la cadena de usuario; esta ruta no lo usa.
    @MockitoBean
    AccessTokenValidationService validation;

    @Test
    void delegaEnElServicioYProyectaSoloIdYUsername() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setUsername("@Ana_h");
        user.setDisplayName("Ana");
        user.setEmail("privado@udesa.edu.ar");
        when(userService.activeUsersByUsernames(List.of("@ANA_H", "@noexiste"))).thenReturn(List.of(user));

        mvc.perform(post(PATH)
                        .header("X-Internal-Api-Key", "test-service-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usernames\":[\"@ANA_H\",\"@noexiste\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(userId.toString()))
                .andExpect(jsonPath("$[0].username").value("@Ana_h"))
                .andExpect(jsonPath("$[0].displayName").doesNotExist())
                .andExpect(jsonPath("$[0].email").doesNotExist());

        verify(userService).activeUsersByUsernames(List.of("@ANA_H", "@noexiste"));
    }

    @Test
    void sinCoincidenciasDevuelveListaVacia() throws Exception {
        when(userService.activeUsersByUsernames(List.of("@noexiste"))).thenReturn(List.of());

        mvc.perform(post(PATH)
                        .header("X-Internal-Api-Key", "test-service-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usernames\":[\"@noexiste\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void sinApiKeyNoLlegaAlServicio() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"usernames\":[\"@ana_h\"]}"))
                .andExpect(status().isUnauthorized());

        verify(userService, never()).activeUsersByUsernames(any());
    }
}
