package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AdminUserCountsClient;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.SecurityNotificationSender;
import com.udesax.identity_service.service.UserActivityCounts;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * #53/#160: buscador y detalle de usuarios del Backoffice sobre HTTP y Postgres
 * real. Cubre lo que el mock del repositorio no puede: el filtro parcial sin
 * mayusculas, el escape de comodines, la exclusion de eliminadas, el orden y
 * los totales de la paginacion. Social y post no corren aca: el cliente de
 * contadores se reemplaza por un mock.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AdminUserSearchIntegrationTest {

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
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    SecurityNotificationSender notificationSender;

    @MockitoBean
    ImageStorage imageStorage;

    @MockitoBean
    AdminUserCountsClient countsClient;

    private User moderator;

    @BeforeEach
    void setUp() {
        clearDatabase();
        moderator = newUser("mod@udesa.edu.ar", "@moderador", Role.MODERATOR, AccountStatus.ACTIVE);
        registeredAt(moderator, "2026-08-01T00:00:00Z");
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void buscaParcialSinMayusculasPorEmailOHandleSinEliminadasYLoMasRecientePrimero() throws Exception {
        User ana = newUser("ana@udesa.edu.ar", "@ana_perez", Role.USER, AccountStatus.ACTIVE);
        registeredAt(ana, "2026-08-10T00:00:00Z");
        User anabel = newUser("anabel@udesa.edu.ar", "@anabel", Role.USER, AccountStatus.SUSPENDED);
        registeredAt(anabel, "2026-08-20T00:00:00Z");
        User porEmail = newUser("mariana@udesa.edu.ar", "@mari", Role.USER, AccountStatus.ACTIVE);
        registeredAt(porEmail, "2026-08-15T00:00:00Z");
        newUser("juan@udesa.edu.ar", "@juanxperez", Role.USER, AccountStatus.ACTIVE);
        newUser("anaborrada@udesa.edu.ar", "@anaborrada", Role.USER, AccountStatus.DELETED);
        String token = login(moderator);

        String body = search(get("/admin/users").param("q", "ANA"), token);

        List<String> emails = JsonPath.read(body, "$.items[*].email");
        assertThat(emails).containsExactly("anabel@udesa.edu.ar", "mariana@udesa.edu.ar", "ana@udesa.edu.ar");
        List<String> statuses = JsonPath.read(body, "$.items[*].status");
        assertThat(statuses).containsExactly("SUSPENDED", "ACTIVE", "ACTIVE");
        assertThat((Integer) JsonPath.read(body, "$.totalElements")).isEqualTo(3);

        // "_" es literal: no matchea "@juanxperez"
        String literal = search(get("/admin/users").param("q", "_perez"), token);
        List<String> literalEmails = JsonPath.read(literal, "$.items[*].email");
        assertThat(literalEmails).containsExactly("ana@udesa.edu.ar");
    }

    @Test
    void sinTextoListaTodasLasCuentasNoEliminadasPaginadasDeAVeinte() throws Exception {
        for (int i = 0; i < 21; i++) {
            newUser("u" + i + "@udesa.edu.ar", "@u" + i, Role.USER, AccountStatus.ACTIVE);
        }
        newUser("borrada@udesa.edu.ar", "@borrada", Role.USER, AccountStatus.DELETED);
        String token = login(moderator);

        String first = search(get("/admin/users"), token);
        String second = search(get("/admin/users").param("page", "1"), token);

        // 21 usuarios + el moderador, sin la eliminada
        assertThat((Integer) JsonPath.read(first, "$.totalElements")).isEqualTo(22);
        assertThat((Integer) JsonPath.read(first, "$.totalPages")).isEqualTo(2);
        assertThat((List<?>) JsonPath.read(first, "$.items")).hasSize(20);
        assertThat((List<?>) JsonPath.read(second, "$.items")).hasSize(2);
        List<String> firstIds = JsonPath.read(first, "$.items[*].id");
        List<String> secondIds = JsonPath.read(second, "$.items[*].id");
        assertThat(firstIds).doesNotContainAnyElementsOf(secondIds);
    }

    @Test
    void unUuidPegadoEnElBuscadorEncuentraEsaCuentaYLaPagina500EsInvalida() throws Exception {
        User ana = newUser("ana@udesa.edu.ar", "@ana", Role.USER, AccountStatus.ACTIVE);
        newUser("otra@udesa.edu.ar", "@otra", Role.USER, AccountStatus.ACTIVE);
        String token = login(moderator);

        String body = search(get("/admin/users").param("q", ana.getId().toString()), token);

        List<String> ids = JsonPath.read(body, "$.items[*].id");
        assertThat(ids).containsExactly(ana.getId().toString());
        mvc.perform(get("/admin/users").param("page", "500").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void elDetalleTraeEstadoFechaDeRegistroYContadores() throws Exception {
        User ana = newUser("ana@udesa.edu.ar", "@ana", Role.USER, AccountStatus.SUSPENDED);
        registeredAt(ana, "2026-08-13T15:04:05Z");
        when(countsClient.counts(ana.getId())).thenReturn(new UserActivityCounts(7L, 12L));

        String body = search(get("/admin/users/{id}", ana.getId()), login(moderator));

        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("SUSPENDED");
        assertThat((String) JsonPath.read(body, "$.createdAt")).isEqualTo("2026-08-13T15:04:05Z");
        assertThat((Integer) JsonPath.read(body, "$.followersCount")).isEqualTo(7);
        assertThat((Integer) JsonPath.read(body, "$.postsCount")).isEqualTo(12);
    }

    @Test
    void elDetalleDeUnaCuentaEliminadaEs404YUnUsuarioRegularRecibe403() throws Exception {
        User borrada = newUser("borrada@udesa.edu.ar", "@borrada", Role.USER, AccountStatus.DELETED);
        User regular = newUser("regular@udesa.edu.ar", "@regular", Role.USER, AccountStatus.ACTIVE);

        mvc.perform(get("/admin/users/{id}", borrada.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login(moderator)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + userLogin(regular)))
                .andExpect(status().isForbidden());
    }

    @Test
    void elBuscadorMuestraLaUltimaConexionSoloDeLoginsExitosos() throws Exception {
        // #172 CA.1: /auth/login y /auth/admin/login exitosos la registran; un
        // intento fallido o un refresh no la tocan, y quien nunca entró queda en null.
        User conectada = newUser("conectada@udesa.edu.ar", "@conectada", Role.USER, AccountStatus.ACTIVE);
        User fallida = newUser("fallida@udesa.edu.ar", "@fallida", Role.USER, AccountStatus.ACTIVE);
        Instant before = Instant.now();
        String refreshToken = JsonPath.read(loginBody("/auth/login", conectada, PASSWORD), "$.refreshToken");
        mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + fallida.getEmail() + "\",\"password\":\"Incorrecta123\"}"))
                .andExpect(status().isUnauthorized());
        String token = login(moderator);
        Instant afterLogins = Instant.now();
        Instant conectadaAt = lastLoginAt(conectada);

        mvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk());
        String body = search(get("/admin/users"), token);

        assertThat(conectadaAt).isBetween(before.minusSeconds(1), afterLogins.plusSeconds(1));
        assertThat(lastLoginAt(conectada)).isEqualTo(conectadaAt); // el refresh no la movió
        assertThat(Instant.parse(lastLoginInPage(body, conectada))).isEqualTo(conectadaAt);
        assertThat(lastLoginInPage(body, fallida)).isNull();
        assertThat(lastLoginInPage(body, moderator)).isNotNull();
    }

    private Instant lastLoginAt(User user) {
        java.sql.Timestamp at = jdbcTemplate.queryForObject(
                "SELECT last_login_at FROM users WHERE id = ?", java.sql.Timestamp.class, user.getId());
        return at == null ? null : at.toInstant();
    }

    private String lastLoginInPage(String body, User user) {
        List<String> values = JsonPath.read(body, "$.items[?(@.id == '" + user.getId() + "')].lastLoginAt");
        assertThat(values).hasSize(1);
        return values.get(0);
    }

    private String loginBody(String path, User user, String password) throws Exception {
        return mvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + user.getEmail() + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private String search(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private String login(User admin) throws Exception {
        return accessToken("/auth/admin/login", admin);
    }

    private String userLogin(User user) throws Exception {
        return accessToken("/auth/login", user);
    }

    private String accessToken(String path, User user) throws Exception {
        String body = mvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private User newUser(String email, String username, Role role, AccountStatus status) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setUsernameNormalized(username);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setStatus(status);
        user.setEmailVerified(true);
        user.setTermsAccepted(true);
        return userRepository.saveAndFlush(user);
    }

    /** created_at lo pone Hibernate al insertar; se fija a mano para controlar el orden. */
    private void registeredAt(User user, String instant) {
        jdbcTemplate.update(
                "UPDATE users SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.parse(instant)),
                user.getId());
    }

    private void clearDatabase() {
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
