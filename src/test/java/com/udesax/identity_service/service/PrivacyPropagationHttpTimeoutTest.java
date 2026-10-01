package com.udesax.identity_service.service;

import com.sun.net.httpserver.HttpServer;
import com.udesax.identity_service.config.RestClientConfig;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PrivacyPropagationHttpTimeoutTest {

    private HttpServer socialServer;
    private ExecutorService socialExecutor;
    private final CountDownLatch releaseSocialResponse = new CountDownLatch(1);

    @AfterEach
    void stopServers() {
        releaseSocialResponse.countDown();
        if (socialServer != null) {
            socialServer.stop(0);
        }
        if (socialExecutor != null) {
            socialExecutor.shutdownNow();
        }
    }

    @Test
    void readTimeoutAcotaUnSocialColgadoYNoLimpiaLaMarca() throws Exception {
        CountDownLatch socialAcceptedRequest = new CountDownLatch(1);

        socialExecutor = Executors.newSingleThreadExecutor();
        socialServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        socialServer.setExecutor(socialExecutor);
        socialServer.createContext("/", exchange -> {
            socialAcceptedRequest.countDown();
            try {
                releaseSocialResponse.await(5, TimeUnit.SECONDS);
                exchange.sendResponseHeaders(200, -1);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        socialServer.start();

        UserRepository userRepository = mock(UserRepository.class);
        PrivacyPropagationMarker marker = mock(PrivacyPropagationMarker.class);
        PrivacyPropagationService service = new PrivacyPropagationService(
                new RestClientConfig().restTemplate(500L, 500L),
                userRepository,
                marker);

        ReflectionTestUtils.setField(
                service,
                "socialServiceBaseUrl",
                "http://127.0.0.1:" + socialServer.getAddress().getPort());
        ReflectionTestUtils.setField(service, "internalApiKey", "test-internal-key");

        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(Instant.now());
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        assertTimeout(Duration.ofSeconds(3), () -> service.acceptPendingFollows(userId));

        assertThat(socialAcceptedRequest.getCount()).isZero();
        verify(marker, never()).clearPendingFollowsSync(any(), any());
    }
}
