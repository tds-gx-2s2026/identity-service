package com.udesax.identity_service;

import com.udesax.identity_service.service.TokenPair;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.PrivacyPropagationMarker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class PrivacyPropagationIntegrationTest {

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
    private PrivacyPropagationMarker propagationMarker;

    @Autowired
    private AuthSessionRepository authSessionRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private EmailVerificationTokenRepository emailVerificationTokenRepository;

    @Autowired
    private DataSource dataSource;

    @MockitoBean
    private RestTemplate restTemplate;

    private int activeConnections() throws java.sql.SQLException {
        return dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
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

    @Test
    void socialArribaRespondePublicoYLimpiaLaMarca() throws Exception {
        User user = createPrivateUser("user1@udesa.edu.ar", "@user1");
        TokenPair tokens = authService.login(user.getEmail(), PASSWORD);

        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());

        mockMvc.perform(patch("/users/me/privacy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isPrivate\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate").value(false));

        User inDb = userRepository.findById(user.getId()).orElseThrow();
        assertThat(inDb.isPrivate()).isFalse();
        assertThat(inDb.getPendingFollowsSyncRequestedAt()).isNull();

        verify(restTemplate, times(1)).postForEntity(eq(expectedUrl), any(), eq(Void.class));
    }

    @Test
    void socialCaidoRespondePublicoYDejaLaMarca() throws Exception {
        User user = createPrivateUser("user2@udesa.edu.ar", "@user2");
        TokenPair tokens = authService.login(user.getEmail(), PASSWORD);

        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenThrow(new ResourceAccessException("Connection refused"));

        mockMvc.perform(patch("/users/me/privacy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isPrivate\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate").value(false));

        User inDb = userRepository.findById(user.getId()).orElseThrow();
        assertThat(inDb.isPrivate()).isFalse();
        assertThat(inDb.getPendingFollowsSyncRequestedAt()).isNotNull();
    }

    @Test
    void limpiezaCondicionalNoBorraUnaMarcaNueva() {
        User user = createPrivateUser("user7@udesa.edu.ar", "@user7");
        Instant valorViejo = Instant.now().minus(60, ChronoUnit.SECONDS).truncatedTo(ChronoUnit.MICROS);
        Instant valorNuevo = Instant.now().truncatedTo(ChronoUnit.MICROS);

        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(valorNuevo);
        userRepository.saveAndFlush(user);

        boolean cleared = propagationMarker.clearPendingFollowsSync(user.getId(), valorViejo);

        assertThat(cleared).isFalse();
        User inDb = userRepository.findById(user.getId()).orElseThrow();
        assertThat(inDb.getPendingFollowsSyncRequestedAt()).isEqualTo(valorNuevo);
    }

    @Test
    void patchNoMantieneTransaccionNiConexionDuranteLaLlamadaASocial() throws Exception {
        User user = createPrivateUser("notx1@udesa.edu.ar", "@notx1");
        TokenPair tokens = authService.login(user.getEmail(), PASSWORD);
        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";

        List<String> observed = new ArrayList<>();
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class))).thenAnswer(inv -> {
            boolean txActive = TransactionSynchronizationManager.isActualTransactionActive();
            int conns = activeConnections();
            assertThat(txActive).isFalse();
            assertThat(TransactionSynchronizationManager.hasResource(dataSource)).isFalse();
            assertThat(conns).isZero();
            observed.add("tx=" + txActive + ",active=" + conns);
            return ResponseEntity.ok().build();
        });

        mockMvc.perform(patch("/users/me/privacy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isPrivate\":false}"))
                .andExpect(status().isOk());

        assertThat(observed).containsExactly("tx=false,active=0");
    }

    @Test
    void socialConRespuestaNo2xxSinExcepcionNoLimpiaLaMarca() throws Exception {
        User user = createPrivateUser("no2xx@udesa.edu.ar", "@no2xx");
        TokenPair tokens = authService.login(user.getEmail(), PASSWORD);

        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenReturn(ResponseEntity.status(302).build());

        mockMvc.perform(patch("/users/me/privacy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isPrivate\":false}"))
                .andExpect(status().isOk());

        User inDb = userRepository.findById(user.getId()).orElseThrow();
        assertThat(inDb.getPendingFollowsSyncRequestedAt()).isNotNull();
    }
}
