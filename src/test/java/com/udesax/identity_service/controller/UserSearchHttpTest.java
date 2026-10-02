package com.udesax.identity_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.SocialBlockClient;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Tag("integration")
class UserSearchHttpTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository users;

    @MockitoBean
    private AccessTokenValidationService accessTokenValidationService;
    // Este test ejercita el stack HTTP completo, pero no le compete la
    // disponibilidad real de social-service (eso lo cubre SocialBlockClientTest
    // y UserSearchServiceTest); sin este mock, cada corrida intentaria una
    // llamada de red real y fallaria por timeout/conexion rechazada.
    @MockitoBean
    private SocialBlockClient socialBlockClient;

    @BeforeEach
    void authenticateAnyBearer() {
        when(accessTokenValidationService.validate(anyString()))
                .thenReturn(new AuthenticatedSession(UUID.randomUUID(), Role.USER, UUID.randomUUID()));
        when(socialBlockClient.blockedIdsFor(any())).thenReturn(List.of());
    }

    @AfterEach
    void clean() {
        users.deleteAll();
    }

    private void user(String handle, String displayName, boolean isPrivate) {
        User u = new User();
        u.setUsername("@" + handle);
        u.setUsernameNormalized("@" + handle.toLowerCase());
        u.setDisplayName(displayName);
        u.setEmail(handle + "@example.com");
        u.setPasswordHash("x");
        u.setStatus(AccountStatus.ACTIVE);
        u.setPrivate(isPrivate);
        users.saveAndFlush(u);
    }

    @Test
    void findsPartialCaseInsensitiveIncludingPrivateAccounts() throws Exception {
        user("juanperez", "Juan Perez", false);
        user("anaprivate", "Ana Juana", true); // matches 'juan' via display name; private
        user("otro", "Otro", false);

        mvc.perform(get("/users/search").param("q", "JUAN").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].username").value("@juanperez")) // handle prefix ranks first
                .andExpect(jsonPath("$.items[?(@.username=='@anaprivate')].isPrivate")
                        .value(true));
    }

    @Test
    void paginatesTwentyPerPageWithCursor() throws Exception {
        for (int i = 0; i < 25; i++) {
            user("juan" + String.format("%02d", i), "x", false);
        }

        mvc.perform(get("/users/search").param("q", "juan").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
    }

    @Test
    void omitsBlockedUsersFromResults() throws Exception {
        // El criterio titular de #198 de punta a punta: la SQL la prueba
        // UserSearchPersistenceTest y el cableado UserSearchServiceTest, pero sin
        // este test que un bloqueado no aparezca en el JSON solo valia por
        // composicion.
        user("juanperez", "Juan Perez", false);
        user("juanbloqueado", "Juan Bloqueado", false);
        UUID blocked =
                users.findByUsernameNormalized("@juanbloqueado").orElseThrow().getId();
        when(socialBlockClient.blockedIdsFor(any())).thenReturn(List.of(blocked));

        mvc.perform(get("/users/search").param("q", "juan").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].username").value("@juanperez"));
    }

    @Test
    void rejectsEmptyQuery() throws Exception {
        // Se fija el cuerpo ademas del status: `handleBusinessError` devolvia
        // `400 BAD_REQUEST "..."` via getMessage() y el handler nuevo devuelve
        // solo el reason. Mobile renderiza `error` tal cual, asi que el contrato
        // queda anclado.
        mvc.perform(get("/users/search").param("q", "   ").header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Búsqueda inválida"));
    }

    @Test
    void rejectsMalformedCursor() throws Exception {
        mvc.perform(get("/users/search")
                        .param("q", "juan")
                        .param("cursor", "!!notbase64!!")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer t"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Cursor de búsqueda inválido"));
    }
}
