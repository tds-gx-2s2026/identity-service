package com.udesax.identity_service;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolución de menciones (udesa-x#108) contra PostgreSQL real: match por
 * username_normalized, case-insensitive y solo cuentas ACTIVE.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Tag("integration")
class UsernameLookupIntegrationTest {

    @DynamicPropertySource
    static void internalApiKey(DynamicPropertyRegistry registry) {
        registry.add("internal.api-key", () -> "test-internal-key");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    private User user(String username, AccountStatus status) {
        User user = new User();
        user.setUsername(username);
        user.setUsernameNormalized(username.toLowerCase());
        user.setDisplayName("Usuario");
        user.setEmail(username.substring(1).toLowerCase() + "@example.com");
        user.setPasswordHash("x");
        user.setStatus(status);
        return users.saveAndFlush(user);
    }

    @Test
    void resuelveCaseInsensitiveYOmiteDesconocidosYCuentasNoActivas() throws Exception {
        User ana = user("@Lk108_Ana", AccountStatus.ACTIVE);
        User bruno = user("@lk108_bruno", AccountStatus.ACTIVE);
        user("@lk108_susp", AccountStatus.SUSPENDED);
        user("@lk108_rev", AccountStatus.UNDER_REVIEW);
        user("@lk108_del", AccountStatus.DELETED);

        mockMvc.perform(post("/internal/users/by-usernames")
                        .header("X-Internal-Api-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"usernames":["@LK108_ANA","lk108_Bruno","@lk108_susp",
                                 "@lk108_rev","@lk108_del","@lk108_noexiste","@lk108_ana"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].id")
                        .value(Matchers.containsInAnyOrder(
                                ana.getId().toString(), bruno.getId().toString())))
                .andExpect(jsonPath("$[*].username").value(Matchers.containsInAnyOrder("@Lk108_Ana", "@lk108_bruno")));
    }
}
