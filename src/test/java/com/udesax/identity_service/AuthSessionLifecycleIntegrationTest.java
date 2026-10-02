package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.dto.ChangePasswordRequest;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.EmailVerificationToken;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AdminAccessRequiredException;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.JwtService;
import com.udesax.identity_service.service.PasswordChangeService;
import com.udesax.identity_service.service.PasswordResetService;
import com.udesax.identity_service.service.RefreshTokenService;
import com.udesax.identity_service.service.SecurityNotificationSender;
import com.udesax.identity_service.service.TokenPair;
import com.udesax.identity_service.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AuthSessionLifecycleIntegrationTest {

    private static final String JWT_SECRET = "integration-secret-that-is-definitely-at-least-32-bytes-000000";

    // El datasource lo provee el entorno: el servicio `postgres` de docker-compose,
    // no un contenedor arrancado por el test. Aca solo fijamos el secret JWT para que
    // coincida con el que usan los helpers de firma (signedToken) de esta clase.
    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> JWT_SECRET);
        registry.add("internal.api-key", () -> "gateway-integration-key");
    }

    @Autowired
    AuthService authService;

    @Autowired
    AccessTokenValidationService accessTokenValidationService;

    @Autowired
    JwtService jwtService;

    @Autowired
    RefreshTokenService refreshTokenService;

    @Autowired
    PasswordResetService passwordResetService;

    @Autowired
    PasswordChangeService passwordChangeService;

    @Autowired
    UserService userService;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuthSessionRepository authSessionRepository;

    @Autowired
    EmailVerificationTokenRepository emailVerificationTokenRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    SecurityNotificationSender notificationSender;

    @MockitoBean
    ImageStorage imageStorage;

    private User user;

    @BeforeEach
    void setUp() {
        clearDatabase();
        user = new User();
        user.setEmail("ana@udesa.edu.ar");
        user.setUsername("@ana");
        user.setUsernameNormalized("@ana");
        user.setPasswordHash(passwordEncoder.encode("Password123"));
        user.setRole(Role.USER);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        user = userRepository.saveAndFlush(user);
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void gatewayStateReflectsRoleLogoutAndSessionOwnership() throws Exception {
        TokenPair pair = login();
        var identity = jwtService.parseAccessToken(pair.accessToken());
        String body = "{\"sub\":\"" + user.getId() + "\",\"sid\":\"" + identity.sid() + "\"}";
        user.setRole(Role.MODERATOR);
        userRepository.saveAndFlush(user);
        mockMvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "gateway-integration-key")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MODERATOR"));
        authService.logout(pair.accessToken());
        mockMvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "gateway-integration-key")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        TokenPair other = login();
        String wrongOwner = "{\"sub\":\"" + UUID.randomUUID() + "\",\"sid\":\""
                + jwtService.parseAccessToken(other.accessToken()).sid() + "\"}";
        mockMvc.perform(post("/internal/auth/session-state")
                        .header("X-Internal-Api-Key", "gateway-integration-key")
                        .contentType("application/json")
                        .content(wrongOwner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void dosLoginsCreanSidDistintosYRefreshConservaElSid() {
        TokenPair first = login();
        TokenPair second = login();

        UUID firstSid = jwtService.parseAccessToken(first.accessToken()).sid();
        UUID secondSid = jwtService.parseAccessToken(second.accessToken()).sid();
        assertThat(firstSid).isNotEqualTo(secondSid);
        assertThat(refreshTokenService.inspect(first.refreshToken()).sessionId())
                .isEqualTo(firstSid);
        assertThat(refreshTokenService.inspect(second.refreshToken()).sessionId())
                .isEqualTo(secondSid);

        TokenPair rotated = authService.refresh(first.refreshToken());

        assertThat(jwtService.parseAccessToken(rotated.accessToken()).sid()).isEqualTo(firstSid);
        assertThat(refreshTokenService.inspect(rotated.refreshToken()).sessionId())
                .isEqualTo(firstSid);
        assertThatThrownBy(() -> refreshTokenService.inspect(first.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void logoutHttpInvalidaAccessYRefreshActualPeroNoOtraSesion() throws Exception {
        TokenPair first = login();
        TokenPair second = login();

        mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Bearer " + first.accessToken()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.sub").value(user.getId().toString()))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(post("/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + first.accessToken()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Bearer " + first.accessToken()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Bearer " + second.accessToken()))
                .andExpect(status().isOk());
        assertThatThrownBy(() -> authService.refresh(first.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);
        assertThat(authService.refresh(second.refreshToken()).accessToken()).isNotBlank();
    }

    @Test
    void validateHttpDevuelveElMismo401ParaTodosLosTokensInvalidos() throws Exception {
        TokenPair pair = login();
        UUID sessionId = jwtService.parseAccessToken(pair.accessToken()).sid();
        User otherUser = newUser("beto@udesa.edu.ar", "@beto");
        UUID otherSessionId = jwtService
                .parseAccessToken(
                        authService.login(otherUser.getEmail(), "Password123").accessToken())
                .sid();
        Date now = new Date();

        java.util.List<String> invalidTokens = java.util.List.of(
                pair.accessToken() + "invalid-signature",
                signedToken(
                        user.getId().toString(),
                        sessionId.toString(),
                        "USER",
                        new Date(now.getTime() - 2_000),
                        new Date(now.getTime() - 1_000)),
                signedToken(user.getId().toString(), null, "USER", now, new Date(now.getTime() + 60_000)),
                signedToken("not-a-uuid", sessionId.toString(), "USER", now, new Date(now.getTime() + 60_000)),
                signedToken(user.getId().toString(), "not-a-uuid", "USER", now, new Date(now.getTime() + 60_000)),
                signedToken(
                        user.getId().toString(),
                        UUID.randomUUID().toString(),
                        "USER",
                        now,
                        new Date(now.getTime() + 60_000)),
                signedToken(
                        user.getId().toString(),
                        otherSessionId.toString(),
                        "USER",
                        now,
                        new Date(now.getTime() + 60_000)),
                signedToken(
                        UUID.randomUUID().toString(),
                        sessionId.toString(),
                        "USER",
                        now,
                        new Date(now.getTime() + 60_000)),
                signedToken(
                        user.getId().toString(),
                        sessionId.toString(),
                        "NOT_A_ROLE",
                        now,
                        new Date(now.getTime() + 60_000)));

        for (String invalidToken : invalidTokens) {
            mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Bearer " + invalidToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error").value("Token de acceso inválido"));
        }

        user.setStatus(AccountStatus.SUSPENDED);
        userRepository.saveAndFlush(user);
        mockMvc.perform(post("/auth/validate").header(HttpHeaders.AUTHORIZATION, "Bearer " + pair.accessToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Token de acceso inválido"));
    }

    @Test
    void resetPasswordInvalidaTodasLasSesiones() {
        TokenPair first = login();
        TokenPair second = login();
        user.setPasswordResetToken("reset-token");
        user.setPasswordResetTokenExpiresAt(Instant.now().plusSeconds(300));
        userRepository.saveAndFlush(user);

        passwordResetService.resetPassword("reset-token", "NuevaPassword123");

        assertInvalid(first);
        assertInvalid(second);
        User updated = userRepository.findById(user.getId()).orElseThrow();
        assertThat(updated.getPasswordResetToken()).isNull();
        assertThat(passwordEncoder.matches("NuevaPassword123", updated.getPasswordHash()))
                .isTrue();
    }

    @Test
    void changePasswordInvalidaTodasLasSesiones() {
        TokenPair first = login();
        TokenPair second = login();

        passwordChangeService.change(
                user.getId(), new ChangePasswordRequest("Password123", "NuevaPassword123", "NuevaPassword123"));

        assertInvalid(first);
        assertInvalid(second);
    }

    @Test
    void lockoutDeCambioDePasswordPersisteSinRevocarSesionesYExpiradoPermiteCambiar() {
        TokenPair first = login();
        TokenPair second = login();
        ChangePasswordRequest wrongPassword =
                new ChangePasswordRequest("Incorrecta123", "NuevaPassword123", "NuevaPassword123");

        for (int attempt = 1; attempt <= 2; attempt++) {
            assertThatThrownBy(() -> passwordChangeService.change(user.getId(), wrongPassword))
                    .isInstanceOf(InvalidCredentialsException.class);

            User persisted = userRepository.findById(user.getId()).orElseThrow();
            assertThat(persisted.getFailedPasswordChangeAttempts()).isEqualTo(attempt);
            assertThat(persisted.getLockedUntil()).isNull();
            assertSessionsRemainActive(first, second);
        }

        Instant thirdAttemptAt = Instant.now();
        assertThatThrownBy(() -> passwordChangeService.change(user.getId(), wrongPassword))
                .isInstanceOf(InvalidCredentialsException.class);

        User locked = userRepository.findById(user.getId()).orElseThrow();
        assertThat(locked.getFailedPasswordChangeAttempts()).isZero();
        assertThat(locked.getLockedUntil())
                .isAfter(thirdAttemptAt.plus(Duration.ofMinutes(14)))
                .isBefore(thirdAttemptAt.plus(Duration.ofMinutes(16)));
        assertSessionsRemainActive(first, second);

        assertThatThrownBy(() -> passwordChangeService.change(
                        user.getId(), new ChangePasswordRequest("Password123", "NuevaPassword123", "NuevaPassword123")))
                .isInstanceOf(AccountLockedException.class);
        User stillLocked = userRepository.findById(user.getId()).orElseThrow();
        assertThat(stillLocked.getLockedUntil()).isEqualTo(locked.getLockedUntil());
        assertSessionsRemainActive(first, second);

        stillLocked.setLockedUntil(Instant.now().minusSeconds(1));
        userRepository.saveAndFlush(stillLocked);
        passwordChangeService.change(
                user.getId(), new ChangePasswordRequest("Password123", "NuevaPassword123", "NuevaPassword123"));

        User changed = userRepository.findById(user.getId()).orElseThrow();
        assertThat(changed.getFailedPasswordChangeAttempts()).isZero();
        assertThat(changed.getLockedUntil()).isNull();
        assertThat(passwordEncoder.matches("NuevaPassword123", changed.getPasswordHash()))
                .isTrue();
        assertInvalid(first);
        assertInvalid(second);
    }

    @Test
    void softDeleteSuspensionYReactivacionNoRevivenSesiones() {
        TokenPair deletedSession = login();
        userService.deleteAccount(user.getId(), "Password123");
        assertInvalid(deletedSession);

        User secondUser = newUser("beto@udesa.edu.ar", "@beto");
        TokenPair suspendedSession = authService.login(secondUser.getEmail(), "Password123");
        userService.changeAccountStatus(secondUser.getId(), AccountStatus.SUSPENDED);
        assertInvalid(suspendedSession);

        userService.changeAccountStatus(secondUser.getId(), AccountStatus.ACTIVE);
        assertInvalid(suspendedSession);
    }

    @Test
    void adminLoginModeradorExitosoEmiteTokenConRolAdmin() {
        user.setRole(Role.MODERATOR);
        userRepository.saveAndFlush(user);

        TokenPair pair = authService.adminLogin(user.getEmail(), "Password123");

        assertThat(jwtService.parseAccessToken(pair.accessToken()).sub()).isEqualTo(user.getId());
    }

    @Test
    void adminLoginUsuarioRegularDevuelve403SinEmitirTokenNiAfectarLoginMovil() {
        assertThatThrownBy(() -> authService.adminLogin(user.getEmail(), "Password123"))
                .isInstanceOf(AdminAccessRequiredException.class);

        User persisted = userRepository.findById(user.getId()).orElseThrow();
        assertThat(persisted.getAdminFailedLoginAttempts()).isZero();
        assertThat(persisted.getAdminLockedUntil()).isNull();
        // el rechazo por rol no interfiere con el login móvil normal
        assertThat(login().accessToken()).isNotBlank();
    }

    @Test
    void adminLoginTresIntentosFallidosBloqueaTreintaMinutosSinAfectarLockoutMovil() {
        user.setRole(Role.MODERATOR);
        userRepository.saveAndFlush(user);
        Instant beforeThirdAttempt = Instant.now();

        for (int attempt = 1; attempt <= 2; attempt++) {
            assertThatThrownBy(() -> authService.adminLogin(user.getEmail(), "Incorrecta123"))
                    .isInstanceOf(InvalidCredentialsException.class);
        }
        // CA.3: el 3er fallo bloquea EN ESE MISMO request (423), no en el próximo
        assertThatThrownBy(() -> authService.adminLogin(user.getEmail(), "Incorrecta123"))
                .isInstanceOf(AccountLockedException.class);

        User locked = userRepository.findById(user.getId()).orElseThrow();
        assertThat(locked.getAdminFailedLoginAttempts()).isZero();
        assertThat(locked.getAdminLockedUntil())
                .isAfter(beforeThirdAttempt.plus(Duration.ofMinutes(29)))
                .isBefore(beforeThirdAttempt.plus(Duration.ofMinutes(31)));
        // el lockout administrativo no bloquea el login móvil de la misma cuenta
        assertThat(locked.getFailedLoginAttempts()).isZero();
        assertThat(locked.getLockedUntil()).isNull();
        assertThat(login().accessToken()).isNotBlank();

        assertThatThrownBy(() -> authService.adminLogin(user.getEmail(), "Password123"))
                .isInstanceOf(AccountLockedException.class);
    }

    @Test
    void lockedUntilTemporalNoInvalidaSesionActiva() {
        TokenPair pair = login();
        user.setLockedUntil(Instant.now().plusSeconds(300));
        userRepository.saveAndFlush(user);

        assertThat(accessTokenValidationService.validate(pair.accessToken()).sub())
                .isEqualTo(user.getId());
    }

    @Test
    void verificacionPersistidaActivaLaCuentaConOpenInViewDeshabilitado() {
        user.setEmailVerified(false);
        userRepository.saveAndFlush(user);
        EmailVerificationToken token = emailVerificationTokenRepository.saveAndFlush(
                EmailVerificationToken.create(user, "verification-token"));

        userService.verifyEmail(token.getToken());

        assertThat(userRepository.findById(user.getId()).orElseThrow().isEmailVerified())
                .isTrue();
        assertThat(emailVerificationTokenRepository
                        .findById(token.getId())
                        .orElseThrow()
                        .isUsed())
                .isTrue();
    }

    @Test
    void soloUnaRotacionConcurrentePuedeGanar() throws Exception {
        TokenPair pair = login();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> refreshAfterBarrier(pair.refreshToken(), ready, start));
            Future<Boolean> second = executor.submit(() -> refreshAfterBarrier(pair.refreshToken(), ready, start));
            ready.await();
            start.countDown();

            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder(true, false);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void falloPosteriorALaRevocacionHaceRollbackCompleto() {
        TokenPair pair = login();
        doThrow(new IllegalStateException("notification unavailable"))
                .when(notificationSender)
                .sendPasswordChanged(user.getEmail());

        assertThatThrownBy(() -> passwordChangeService.change(
                        user.getId(), new ChangePasswordRequest("Password123", "NuevaPassword123", "NuevaPassword123")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(accessTokenValidationService.validate(pair.accessToken()).sub())
                .isEqualTo(user.getId());
        assertThat(refreshTokenService.inspect(pair.refreshToken()).userId()).isEqualTo(user.getId());
        assertThat(passwordEncoder.matches(
                        "Password123",
                        userRepository.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    private boolean refreshAfterBarrier(String refreshToken, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            authService.refresh(refreshToken);
            return true;
        } catch (InvalidRefreshTokenException exception) {
            return false;
        }
    }

    private String signedToken(String subject, String sessionId, String role, Date issuedAt, Date expiresAt) {
        var builder = Jwts.builder()
                .subject(subject)
                .claim("role", role)
                .issuedAt(issuedAt)
                .expiration(expiresAt);
        if (sessionId != null) {
            builder.claim("sid", sessionId);
        }
        return builder.signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    private TokenPair login() {
        return authService.login(user.getEmail(), "Password123");
    }

    private void assertSessionsRemainActive(TokenPair... pairs) {
        for (TokenPair pair : pairs) {
            assertThat(accessTokenValidationService.validate(pair.accessToken()).sub())
                    .isEqualTo(user.getId());
            assertThat(refreshTokenService.inspect(pair.refreshToken()).userId())
                    .isEqualTo(user.getId());
        }
    }

    private User newUser(String email, String username) {
        User newUser = new User();
        newUser.setEmail(email);
        newUser.setUsername(username);
        newUser.setUsernameNormalized(username);
        newUser.setPasswordHash(passwordEncoder.encode("Password123"));
        newUser.setRole(Role.USER);
        newUser.setStatus(AccountStatus.ACTIVE);
        newUser.setEmailVerified(true);
        return userRepository.saveAndFlush(newUser);
    }

    private void assertInvalid(TokenPair pair) {
        assertThatThrownBy(() -> accessTokenValidationService.validate(pair.accessToken()))
                .isInstanceOf(InvalidAccessTokenException.class);
        assertThatThrownBy(() -> authService.refresh(pair.refreshToken()))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    private void clearDatabase() {
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
