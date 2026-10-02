package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.PrivacyReconciliationService;
import com.udesax.identity_service.service.ProfileImageService;
import com.udesax.identity_service.service.TokenPair;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class PrivacyConcurrentWriteIntegrationTest {

    private static final String PASSWORD = "ValidPassword123!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthService authService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PrivacyReconciliationService reconciliationService;

    @Autowired
    private ProfileImageService profileImageService;

    @Autowired
    private AuthSessionRepository authSessionRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private EmailVerificationTokenRepository emailVerificationTokenRepository;

    @MockitoBean
    private RestTemplate restTemplate;

    @MockitoBean
    private ImageStorage imageStorage;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("app.privacy.reconcile-enabled", () -> "false");
        registry.add("app.deletion.reconcile-enabled", () -> "false");
        registry.add("app.social-service.base-url", () -> "http://localhost:8001");
        registry.add("internal.api-key", () -> "test-internal-key");
    }

    @BeforeEach
    void setUp() {
        emailVerificationTokenRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User createPrivateUser(String email, String username) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setUsernameNormalized(username.toLowerCase());
        user.setDisplayName("Test " + username);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(Role.USER);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        user.setTermsAccepted(true);
        user.setPrivate(true);
        return userRepository.saveAndFlush(user);
    }

    private String token(User user) {
        TokenPair tokens = authService.login(user.getEmail(), PASSWORD);
        return tokens.accessToken();
    }

    private ResultActions patchPrivacy(String token, boolean isPrivate) throws Exception {
        return mockMvc.perform(patch("/users/me/privacy")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"isPrivate\":" + isPrivate + "}"));
    }

    private static byte[] pngBytes() {
        try {
            BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void escrituraConcurrenteDeAvatarNoResucitaLaPrivacidadNiLaMarca() throws Exception {
        User u = createPrivateUser("concurrent@udesa.edu.ar", "@concurrent");
        String t = token(u);

        String expectedUrl = "http://localhost:8001/internal/users/" + u.getId() + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenThrow(new ResourceAccessException("social down"));

        patchPrivacy(t, false).andExpect(status().isOk());
        Instant markBeforePrivate =
                userRepository.findById(u.getId()).orElseThrow().getPendingFollowsSyncRequestedAt();
        assertThat(markBeforePrivate).as("marca previa a volver a privada").isNotNull();

        CountDownLatch avatarReadUser = new CountDownLatch(1);
        CountDownLatch releaseAvatar = new CountDownLatch(1);
        when(imageStorage.store(any(), anyLong(), anyLong(), anyString())).thenAnswer(inv -> {
            avatarReadUser.countDown();
            releaseAvatar.await(10, TimeUnit.SECONDS);
            return "avatar-key.png";
        });

        MockMultipartFile png = new MockMultipartFile("file", "a.png", "image/png", pngBytes());
        CompletableFuture<User> avatar =
                CompletableFuture.supplyAsync(() -> profileImageService.updateAvatar(u.getId(), png));
        assertThat(avatarReadUser.await(10, TimeUnit.SECONDS)).isTrue();

        patchPrivacy(t, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate").value(true));

        releaseAvatar.countDown();
        avatar.get(10, TimeUnit.SECONDS);

        clearInvocations(restTemplate);
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());
        reconciliationService.reconcile();

        User db = userRepository.findById(u.getId()).orElseThrow();
        int socialCalls = org.mockito.Mockito.mockingDetails(restTemplate)
                .getInvocations()
                .size();

        assertThat(db.isPrivate()).as("is_private persistido").isTrue();
        assertThat(db.getPendingFollowsSyncRequestedAt()).as("marca").isNull();
        assertThat(socialCalls).as("llamadas a Social en reconcile").isZero();
        assertThat(db.getAvatarKey()).as("avatar_key guardado").isEqualTo("avatar-key.png");
    }
}
