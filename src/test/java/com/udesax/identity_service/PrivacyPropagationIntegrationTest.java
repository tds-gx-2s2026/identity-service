package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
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
import com.udesax.identity_service.service.PrivacyPropagationMarker;
import com.udesax.identity_service.service.PrivacyReconciliationService;
import com.udesax.identity_service.service.TokenPair;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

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
    private PrivacyReconciliationService reconciliationService;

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
    void reconciliacionConSocialRecuperadoLimpiaLaMarca() {
        User user = createPrivateUser("user3@udesa.edu.ar", "@user3");
        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        userRepository.saveAndFlush(user);

        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());

        reconciliationService.reconcile();

        User inDb = userRepository.findById(user.getId()).orElseThrow();
        assertThat(inDb.getPendingFollowsSyncRequestedAt()).isNull();
        verify(restTemplate, times(1)).postForEntity(eq(expectedUrl), any(), eq(Void.class));
    }

    @Test
    void reintentoNoVuelveALlamarUnaVezConfirmado() {
        User user = createPrivateUser("user4@udesa.edu.ar", "@user4");
        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        userRepository.saveAndFlush(user);

        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());

        reconciliationService.reconcile();

        User inDb = userRepository.findById(user.getId()).orElseThrow();
        assertThat(inDb.getPendingFollowsSyncRequestedAt()).isNull();
        verify(restTemplate, times(1)).postForEntity(eq(expectedUrl), any(), eq(Void.class));

        // Segundo barrido: la marca ya es NULL, no debe haber llamadas adicionales
        reconciliationService.reconcile();
        verifyNoMoreInteractions(restTemplate);
    }

    @Test
    void volverAPrivadaLimpiaLaMarcaYElBarridoNoLlama() throws Exception {
        User user = createPrivateUser("user5@udesa.edu.ar", "@user5");
        TokenPair tokens = authService.login(user.getEmail(), PASSWORD);

        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class)))
                .thenThrow(new ResourceAccessException("Social down"));

        // Pasa a publica con Social caido
        mockMvc.perform(patch("/users/me/privacy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isPrivate\":false}"))
                .andExpect(status().isOk());

        User afterPublic = userRepository.findById(user.getId()).orElseThrow();
        assertThat(afterPublic.isPrivate()).isFalse();
        assertThat(afterPublic.getPendingFollowsSyncRequestedAt()).isNotNull();

        // Vuelve a privada
        mockMvc.perform(patch("/users/me/privacy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isPrivate\":true}"))
                .andExpect(status().isOk());

        User afterPrivate = userRepository.findById(user.getId()).orElseThrow();
        assertThat(afterPrivate.isPrivate()).isTrue();
        assertThat(afterPrivate.getPendingFollowsSyncRequestedAt()).isNull();

        clearInvocations(restTemplate);

        // Barrido de reconciliacion
        reconciliationService.reconcile();
        verify(restTemplate, never()).postForEntity(any(), any(), any());
    }

    @Test
    void barridoSeleccionaSoloActivasPublicasConMarca() {
        // Cuenta 1: ACTIVE, publica con marca (debe aparecer)
        User u1 = createPrivateUser("u1@udesa.edu.ar", "@u1");
        u1.setPrivate(false);
        u1.setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        userRepository.saveAndFlush(u1);

        // Cuenta 2: ACTIVE, privada con marca forzada (debe quedar fuera)
        User u2 = createPrivateUser("u2@udesa.edu.ar", "@u2");
        u2.setPrivate(true);
        u2.setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        userRepository.saveAndFlush(u2);

        // Cuenta 3: SUSPENDED, publica con marca (debe quedar fuera)
        User u3 = createPrivateUser("u3@udesa.edu.ar", "@u3");
        u3.setStatus(AccountStatus.SUSPENDED);
        u3.setPrivate(false);
        u3.setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        userRepository.saveAndFlush(u3);

        // Cuenta 4: ACTIVE, publica sin marca (debe quedar fuera)
        User u4 = createPrivateUser("u4@udesa.edu.ar", "@u4");
        u4.setPrivate(false);
        u4.setPendingFollowsSyncRequestedAt(null);
        userRepository.saveAndFlush(u4);

        List<UUID> pendingIds = userRepository.findIdsWithPendingFollowsSync(AccountStatus.ACTIVE);

        assertThat(pendingIds).containsExactly(u1.getId());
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
            assertThat(TransactionSynchronizationManager.hasResource(dataSource))
                    .isFalse();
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
    void reconciliacionNoMantieneTransaccionNiConexionDuranteLaLlamadaASocial() throws Exception {
        User user = createPrivateUser("notx2@udesa.edu.ar", "@notx2");
        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        userRepository.saveAndFlush(user);

        String expectedUrl = "http://localhost:8001/internal/users/" + user.getId() + "/accept-pending-follows";
        List<String> observed = new ArrayList<>();
        when(restTemplate.postForEntity(eq(expectedUrl), any(), eq(Void.class))).thenAnswer(inv -> {
            boolean txActive = TransactionSynchronizationManager.isActualTransactionActive();
            int conns = activeConnections();
            assertThat(txActive).isFalse();
            assertThat(TransactionSynchronizationManager.hasResource(dataSource))
                    .isFalse();
            assertThat(conns).isZero();
            observed.add("tx=" + txActive + ",active=" + conns);
            return ResponseEntity.ok().build();
        });

        reconciliationService.reconcile();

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
