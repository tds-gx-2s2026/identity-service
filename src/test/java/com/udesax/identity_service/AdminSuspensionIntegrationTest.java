package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.JwtService;
import com.udesax.identity_service.service.SecurityNotificationSender;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * #162: bloqueo administrativo de punta a punta sobre HTTP y Postgres real. El
 * punto central es CA.2: el access token que el usuario ya tenia deja de servir
 * en el request siguiente, sin esperar a que expire.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AdminSuspensionIntegrationTest {

    private static final String PASSWORD = "Password123";

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> "integration-secret-that-is-definitely-at-least-32-bytes-000000");
        registry.add("internal.api-key", () -> "gateway-integration-key");
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuthSessionRepository authSessionRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    EmailVerificationTokenRepository emailVerificationTokenRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtService jwtService;

    @MockitoBean
    SecurityNotificationSender notificationSender;

    @MockitoBean
    ImageStorage imageStorage;

    private User student;
    private User moderator;

    @BeforeEach
    void setUp() {
        clearDatabase();
        student = newUser("ana@udesa.edu.ar", "@ana", Role.USER);
        moderator = newUser("mod@udesa.edu.ar", "@moderador", Role.MODERATOR);
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void suspenderInvalidaEnElActoElAccessTokenVigenteYElRefresh() throws Exception {
        String[] studentTokens = login("/auth/login", student);
        String adminToken = login("/auth/admin/login", moderator)[0];
        me(studentTokens[0]).andExpect(status().isOk());

        suspend(adminToken, student.getId(), "{\"reason\":\"Spam reiterado\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.suspensionReason").value("Spam reiterado"));

        // CA.2: mismo access token, sin esperar a que expire
        me(studentTokens[0]).andExpect(status().isUnauthorized());
        sessionState(studentTokens[0]).andExpect(jsonPath("$.active").value(false));
        mvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + studentTokens[1] + "\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials(student)))
                .andExpect(status().isForbidden());

        // CA.1: el motivo queda persistido junto con quien suspendio
        User persisted = userRepository.findById(student.getId()).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(AccountStatus.SUSPENDED);
        assertThat(persisted.getSuspensionReason()).isEqualTo("Spam reiterado");
        assertThat(persisted.getSuspendedBy()).isEqualTo(moderator.getId());
        assertThat(persisted.getSuspendedAt()).isNotNull();
    }

    @Test
    void sinMotivoNoSeSuspendeYLaSesionSigueViva() throws Exception {
        String studentToken = login("/auth/login", student)[0];
        String adminToken = login("/auth/admin/login", moderator)[0];

        suspend(adminToken, student.getId(), "{\"reason\":\"  \"}").andExpect(status().isBadRequest());

        me(studentToken).andExpect(status().isOk());
        assertThat(userRepository.findById(student.getId()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void usuarioRegularNoPuedeSuspender() throws Exception {
        User other = newUser("beto@udesa.edu.ar", "@beto", Role.USER);
        String studentToken = login("/auth/login", student)[0];

        suspend(studentToken, other.getId(), "{\"reason\":\"Spam\"}").andExpect(status().isForbidden());

        assertThat(userRepository.findById(other.getId()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void reactivarPermiteVolverAEntrarConservaElMotivoYNoReviveLaSesionVieja() throws Exception {
        String oldStudentToken = login("/auth/login", student)[0];
        String adminToken = login("/auth/admin/login", moderator)[0];
        suspend(adminToken, student.getId(), "{\"reason\":\"Spam\"}").andExpect(status().isOk());

        mvc.perform(post("/admin/users/{id}/reactivate", student.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        me(oldStudentToken).andExpect(status().isUnauthorized());
        me(login("/auth/login", student)[0]).andExpect(status().isOk());
        User reactivated = userRepository.findById(student.getId()).orElseThrow();
        assertThat(reactivated.getSuspensionReason()).isEqualTo("Spam");
        assertThat(reactivated.getSuspendedBy()).isEqualTo(moderator.getId());
    }

    @Test
    void laBusquedaExactaEncuentraPorHandleYEmail() throws Exception {
        String adminToken = login("/auth/admin/login", moderator)[0];

        mvc.perform(get("/admin/users/lookup")
                        .param("q", "@ANA")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(student.getId().toString()));
        mvc.perform(get("/admin/users/lookup")
                        .param("q", "ana@udesa.edu.ar")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(student.getId().toString()));
    }

    private String[] login(String path, User user) throws Exception {
        String body = mvc.perform(
                        post(path).contentType(MediaType.APPLICATION_JSON).content(credentials(user)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return new String[] {
            com.jayway.jsonpath.JsonPath.read(body, "$.accessToken"),
            com.jayway.jsonpath.JsonPath.read(body, "$.refreshToken")
        };
    }

    private ResultActions me(String accessToken) throws Exception {
        return mvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
    }

    private ResultActions sessionState(String accessToken) throws Exception {
        // El Gateway consulta este endpoint en cada request protegido.
        var identity = jwtService.parseAccessToken(accessToken);
        return mvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "gateway-integration-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sub\":\"" + identity.sub() + "\",\"sid\":\"" + identity.sid() + "\"}"))
                .andExpect(status().isOk());
    }

    private ResultActions suspend(String accessToken, UUID targetId, String body) throws Exception {
        return mvc.perform(post("/admin/users/{id}/suspend", targetId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String credentials(User user) {
        return "{\"identifier\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}";
    }

    private User newUser(String email, String username, Role role) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setUsernameNormalized(username);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        return userRepository.saveAndFlush(user);
    }

    private void clearDatabase() {
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
