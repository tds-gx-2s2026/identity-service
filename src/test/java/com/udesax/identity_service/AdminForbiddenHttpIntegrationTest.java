package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.SecurityNotificationSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

/**
 * Rol insuficiente en rutas administrativas contra el servidor HTTP real, no
 * MockMvc. MockMvc no reproduce el error dispatch del contenedor: un 403 de
 * Spring Security que pasa por /error puede terminar como 401 en la app real.
 * CA.2 de udesa-x#57 exige 403 para MODERATOR en la exportacion.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminForbiddenHttpIntegrationTest {

    private static final String PASSWORD = "Password123";

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> "integration-secret-that-is-definitely-at-least-32-bytes-000000");
        registry.add("internal.api-key", () -> "gateway-integration-key");
    }

    @LocalServerPort
    int port;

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

    @MockitoBean
    SecurityNotificationSender notificationSender;

    @MockitoBean
    ImageStorage imageStorage;

    private RestClient http;
    private User moderator;
    private User student;
    private User superadmin;

    @BeforeEach
    void setUp() {
        clearDatabase();
        http = RestClient.builder().baseUrl("http://localhost:" + port).build();
        superadmin = newUser("root@udesa.edu.ar", "@root", Role.SUPERADMIN);
        moderator = newUser("mod@udesa.edu.ar", "@moderador", Role.MODERATOR);
        student = newUser("ana@udesa.edu.ar", "@ana", Role.USER);
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void moderadorRecibe403AlExportar() {
        String token = login("/auth/admin/login", moderator);

        assertThat(get("/admin/users/export", token)).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void usuarioRegularRecibe403EnRutasAdministrativas() {
        String token = login("/auth/login", student);

        assertThat(get("/admin/users/export", token)).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get("/admin/users/lookup?q=@ana", token)).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void sinTokenSigueSiendo401YSuperadminExporta() {
        assertThat(get("/admin/users/export", null)).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/admin/users/export", login("/auth/admin/login", superadmin)))
                .isEqualTo(HttpStatus.OK);
    }

    private HttpStatus get(String path, String token) {
        return http.get()
                .uri(path)
                .headers(headers -> {
                    if (token != null) {
                        headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                    }
                })
                .exchange((request, response) ->
                        HttpStatus.valueOf(response.getStatusCode().value()));
    }

    private String login(String path, User user) {
        String body = http.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"identifier\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}")
                .retrieve()
                .body(String.class);
        return JsonPath.read(body, "$.accessToken");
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
