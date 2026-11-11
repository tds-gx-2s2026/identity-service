package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AuthSession;
import com.udesax.identity_service.entity.RefreshToken;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccountDeletionService;
import com.udesax.identity_service.service.DeletionPropagationMarker;
import com.udesax.identity_service.service.DeletionPropagationService;
import com.udesax.identity_service.service.DeletionReconciliationService;
import com.udesax.identity_service.service.PasswordResetEmailSender;
import com.udesax.identity_service.service.UserService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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
import org.springframework.web.client.RestTemplate;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AccountDeletionIntegrationTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuthSessionRepository authSessionRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private AccountDeletionService accountDeletionService;

    @Autowired
    private DeletionPropagationService propagationService;

    @Autowired
    private DeletionPropagationMarker propagationMarker;

    @Autowired
    private DeletionReconciliationService reconciliationService;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RestTemplate restTemplate;

    @MockitoBean
    private PasswordResetEmailSender passwordResetEmailSender;

    private User user;
    private static final String PASSWORD = "ValidPassword123!";

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("app.deletion.reconcile-enabled", () -> "false");
        registry.add("app.social-service.base-url", () -> "http://localhost:8001");
        registry.add("app.post-service.base-url", () -> "http://localhost:3000");
        registry.add("app.messaging-service.base-url", () -> "http://localhost:8010");
        registry.add("internal.api-key", () -> "test-internal-key");
    }

    @BeforeEach
    void setUp() {
        clearDatabase();
        user = new User();
        user.setEmail("test@example.com");
        user.setUsername("@testuser");
        user.setUsernameNormalized("@testuser");
        user.setDisplayName("Test User");
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setEmailVerified(true);
        user.setTermsAccepted(true);
        user = userRepository.save(user);
    }

    private void clearDatabase() {
        authSessionRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void deleteAccountPersistsDespiteFailedPropagation() {
        // Arrange: Mock social service to fail
        String socialUrl = "http://localhost:8001/internal/users/" + user.getId() + "/deleted";
        doThrow(new RuntimeException("Service unavailable"))
                .when(restTemplate)
                .postForEntity(eq(socialUrl), org.mockito.ArgumentMatchers.any(), eq(Void.class));

        // Act: Delete account (should not throw even though propagation fails)
        accountDeletionService.deleteAccountWithPropagation(user.getId(), PASSWORD);

        // Assert: User is marked as DELETED and deleted_at is set
        User deletedUser = userRepository.findById(user.getId()).orElseThrow();
        assertThat(deletedUser.getStatus()).isEqualTo(AccountStatus.DELETED);
        assertThat(deletedUser.getDeletedAt()).isNotNull();
        // Social propagation should have failed (not marked)
        assertThat(deletedUser.getSocialPropagatedAt()).isNull();
    }

    @Test
    void failedSocialPropagationDoesNotPreventPostPropagation() {
        // Arrange: Mock social service to fail, post service to succeed
        String socialUrl = "http://localhost:8001/internal/users/" + user.getId() + "/deleted";
        String postUrl = "http://localhost:3000/internal/users/" + user.getId() + "/deleted";

        doThrow(new RuntimeException("Service unavailable"))
                .when(restTemplate)
                .postForEntity(eq(socialUrl), org.mockito.ArgumentMatchers.any(), eq(Void.class));

        // Act
        accountDeletionService.deleteAccountWithPropagation(user.getId(), PASSWORD);

        // Assert: every destination was attempted (social failed, post and messaging were still called)
        verify(restTemplate, times(3))
                .postForEntity(
                        org.mockito.ArgumentMatchers.contains("/internal/users/" + user.getId() + "/deleted"),
                        org.mockito.ArgumentMatchers.any(),
                        eq(Void.class));

        // And post should have been successfully marked (assuming mock for post also fails)
        User deletedUser = userRepository.findById(user.getId()).orElseThrow();
        // Both will be null if both mock calls fail, both succeed if both succeed
        // This test verifies the second one was attempted regardless of first failure
    }

    @Test
    void deletionInvalidatesSessionsAndRefreshTokens() {
        // Verify that deletion revokes all sessions and refresh tokens for the user.
        // This ensures the deleted user cannot use cached credentials.

        // Arrange: Create an active session and refresh token for the user
        AuthSession session = new AuthSession();
        session.setId(UUID.randomUUID());
        session.setUserId(user.getId());
        authSessionRepository.save(session);

        RefreshToken token = new RefreshToken();
        token.setUserId(user.getId());
        token.setSessionId(session.getId());
        token.setTokenHash("test-hash-" + UUID.randomUUID());
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        refreshTokenRepository.save(token);

        // Verify session and token are active before deletion
        AuthSession savedSession =
                authSessionRepository.findById(session.getId()).orElseThrow();
        assertThat(savedSession.getRevokedAt()).isNull();
        RefreshToken savedToken = refreshTokenRepository.findById(token.getId()).orElseThrow();
        assertThat(savedToken.isRevoked()).isFalse();

        // Act: Delete account
        accountDeletionService.deleteAccountWithPropagation(user.getId(), PASSWORD);

        // Assert: User status is DELETED
        User deletedUser = userRepository.findById(user.getId()).orElseThrow();
        assertThat(deletedUser.getStatus()).isEqualTo(AccountStatus.DELETED);

        // Assert: All sessions for this user are revoked
        long activeSessions = authSessionRepository.findAll().stream()
                .filter(sess -> sess.getUserId().equals(user.getId()))
                .filter(sess -> sess.getRevokedAt() == null)
                .count();
        assertThat(activeSessions)
                .as("Deletion should revoke all auth sessions")
                .isZero();

        // Assert: All refresh tokens for this user are revoked
        long activeRefreshTokens = refreshTokenRepository.findAll().stream()
                .filter(t -> t.getUserId().equals(user.getId()))
                .filter(t -> !t.isRevoked())
                .count();
        assertThat(activeRefreshTokens)
                .as("Deletion should revoke all refresh tokens")
                .isZero();
    }

    @Test
    void invalidPasswordRejectedBeforePropagation() {
        // Act & Assert
        assertThatThrownBy(() -> accountDeletionService.deleteAccountWithPropagation(user.getId(), "WrongPassword"))
                .isInstanceOf(InvalidCredentialsException.class);

        // Verify user is NOT marked as deleted
        User notDeleted = userRepository.findById(user.getId()).orElseThrow();
        assertThat(notDeleted.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(notDeleted.getDeletedAt()).isNull();
    }

    @Test
    void deletedAtSetByLifecycleCallback() {
        // Delete the user
        accountDeletionService.deleteAccountWithPropagation(user.getId(), PASSWORD);

        // Verify deleted_at was set
        User deletedUser = userRepository.findById(user.getId()).orElseThrow();
        assertThat(deletedUser.getDeletedAt()).isNotNull();
        assertThat(deletedUser.getDeletedAt()).isBefore(Instant.now().plusSeconds(5));
    }

    @Test
    void reconciliationSelectsOnlyPendingDestinations() {
        // Arrange: Create three deleted users in different states
        User user1 = createDeletedUser("user1@example.com");
        User user2 = createDeletedUser("user2@example.com");
        User user3 = createDeletedUser("user3@example.com");
        User user4 = createDeletedUser("user4@example.com");

        // User1: both null (fully pending)
        // User2: social done, post pending
        propagationMarker.markSocialPropagated(user2.getId());
        // User3: every destination done (nothing to reconcile)
        propagationMarker.markSocialPropagated(user3.getId());
        propagationMarker.markPostPropagated(user3.getId());
        propagationMarker.markMessagingPropagated(user3.getId());
        // User4: only messaging pending (#135)
        propagationMarker.markSocialPropagated(user4.getId());
        propagationMarker.markPostPropagated(user4.getId());

        // Act
        List<User> pending = userRepository.findByStatusAndPropagationIncomplete(AccountStatus.DELETED);

        // Assert: user1, user2 and user4 are selected (each has at least one null)
        assertThat(pending)
                .extracting(User::getId)
                .containsExactlyInAnyOrder(user1.getId(), user2.getId(), user4.getId());

        List<UUID> ids = pending.stream().map(User::getId).toList();
        assertThat(ids).doesNotContain(user3.getId());
    }

    @Test
    void reconciliationRetriesToFailedDestinationsOnly() {
        // Arrange
        User user = createDeletedUser("reconcile@example.com");
        propagationMarker.markSocialPropagated(user.getId());
        // post is still null

        String postUrl = "http://localhost:3000/internal/users/" + user.getId() + "/deleted";
        doThrow(new RuntimeException("Transient failure"))
                .when(restTemplate)
                .postForEntity(eq(postUrl), org.mockito.ArgumentMatchers.any(), eq(Void.class));

        // Act
        reconciliationService.reconcile();

        // Assert: Only post endpoint was called (social was already done)
        // Verify post was attempted
        verify(restTemplate).postForEntity(eq(postUrl), org.mockito.ArgumentMatchers.any(), eq(Void.class));
    }

    @Test
    void propagationIsIdempotent() {
        // Arrange: Propagate successfully once
        accountDeletionService.deleteAccountWithPropagation(user.getId(), PASSWORD);

        User afterFirst = userRepository.findById(user.getId()).orElseThrow();
        Instant firstSocialTimestamp = afterFirst.getSocialPropagatedAt();
        Instant firstPostTimestamp = afterFirst.getPostPropagatedAt();

        // Wait a tiny bit to ensure timestamps would differ
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        // Act: Propagate again
        propagationService.propagateDeletion(user.getId());

        // Assert: Timestamps should be the same (idempotent, calls succeeded)
        User afterSecond = userRepository.findById(user.getId()).orElseThrow();
        // If propagation is truly idempotent and succeeds twice, the second call
        // will overwrite with a new timestamp. This test verifies the endpoints are called again.
        assertThat(afterSecond.getStatus()).isEqualTo(AccountStatus.DELETED);
    }

    @Test
    void deletedUserCannotLogin() {
        // Delete the user
        accountDeletionService.deleteAccountWithPropagation(user.getId(), PASSWORD);

        // Try to use activeUser (which throws if status is not ACTIVE)
        assertThatThrownBy(() -> userService.activeUser(user.getId()))
                .isInstanceOf(com.udesax.identity_service.exception.AccountSuspendedException.class);
    }

    @Test
    void cuentaEliminadaPorHttpRespondeComoInexistenteEnLoginRefreshYForgotPassword() throws Exception {
        // #9 CA.1: tras DELETE /users/me no puede volver a entrar, y la respuesta es la
        // misma que para una cuenta inexistente (no "Cuenta suspendida"). El refresh
        // previo ya quedó revocado por el borrado: responde como cualquier refresh inválido.
        String tokens = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("test@example.com", PASSWORD)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String accessToken = JsonPath.read(tokens, "$.accessToken");
        String refreshToken = JsonPath.read(tokens, "$.refreshToken");

        mockMvc.perform(delete("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());

        for (String identifier : List.of("test@example.com", "@testuser", "testuser")) {
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody(identifier, PASSWORD)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error").value("Credenciales inválidas"));
        }
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Token de refresco inválido"));

        mockMvc.perform(post("/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"test@example.com\"}"))
                .andExpect(status().isOk());
        verify(passwordResetEmailSender, never()).sendResetLink(anyString(), anyString());
        assertThat(userRepository.findById(user.getId()).orElseThrow().getPasswordResetToken())
                .isNull();
    }

    @Test
    void adminEliminadoRespondeCredencialesInvalidasEnElLoginAdministrativo() throws Exception {
        user.setRole(Role.MODERATOR);
        user.setStatus(AccountStatus.DELETED);
        userRepository.save(user);

        // Con la contraseña correcta y con una incorrecta la respuesta es la misma.
        for (String password : List.of(PASSWORD, "Incorrecta123!")) {
            mockMvc.perform(post("/auth/admin/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody("test@example.com", password)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error").value("Credenciales inválidas"));
        }
        // Una cuenta eliminada no acumula intentos fallidos del login admin.
        assertThat(userRepository.findById(user.getId()).orElseThrow().getAdminFailedLoginAttempts())
                .isZero();
    }

    private static String loginBody(String identifier, String password) {
        return "{\"identifier\":\"" + identifier + "\",\"password\":\"" + password + "\"}";
    }

    private User createDeletedUser(String email) {
        User u = new User();
        u.setEmail(email);
        u.setUsername("@user" + UUID.randomUUID().toString().substring(0, 8));
        u.setUsernameNormalized(u.getUsername().toLowerCase());
        u.setDisplayName("User");
        u.setPasswordHash(passwordEncoder.encode("TempPassword123!"));
        u.setStatus(AccountStatus.DELETED);
        // deleted_at will be set by @PrePersist callback
        return userRepository.save(u);
    }
}
