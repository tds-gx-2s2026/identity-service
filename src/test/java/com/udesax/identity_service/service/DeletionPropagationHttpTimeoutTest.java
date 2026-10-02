package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.sun.net.httpserver.HttpServer;
import com.udesax.identity_service.config.RestClientConfig;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class DeletionPropagationHttpTimeoutTest {

    private HttpServer socialServer;
    private HttpServer postServer;
    private ExecutorService socialExecutor;
    private ExecutorService postExecutor;
    private final CountDownLatch releaseSocialResponse = new CountDownLatch(1);

    @AfterEach
    void stopServers() {
        releaseSocialResponse.countDown();
        if (socialServer != null) {
            socialServer.stop(0);
        }
        if (postServer != null) {
            postServer.stop(0);
        }
        if (socialExecutor != null) {
            socialExecutor.shutdownNow();
        }
        if (postExecutor != null) {
            postExecutor.shutdownNow();
        }
    }

    @Test
    void readTimeoutBoundsAStalledDestinationAndStillAttemptsTheNextOne() throws Exception {
        AtomicBoolean postWasCalled = new AtomicBoolean(false);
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

        postExecutor = Executors.newSingleThreadExecutor();
        postServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        postServer.setExecutor(postExecutor);
        postServer.createContext("/", exchange -> {
            postWasCalled.set(true);
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        postServer.start();

        DeletionPropagationMarker marker = mock(DeletionPropagationMarker.class);
        DeletionPropagationService service =
                new DeletionPropagationService(new RestClientConfig().restTemplate(500L, 500L), marker);
        ReflectionTestUtils.setField(
                service,
                "socialServiceBaseUrl",
                "http://127.0.0.1:" + socialServer.getAddress().getPort());
        ReflectionTestUtils.setField(
                service,
                "postServiceBaseUrl",
                "http://127.0.0.1:" + postServer.getAddress().getPort());
        ReflectionTestUtils.setField(service, "internalApiKey", "test-internal-key");
        UUID userId = UUID.randomUUID();

        assertTimeout(Duration.ofSeconds(3), () -> service.propagateDeletion(userId));

        assertThat(socialAcceptedRequest.getCount()).isZero();
        assertThat(postWasCalled).isTrue();
        verify(marker, never()).markSocialPropagated(userId);
        verify(marker).markPostPropagated(userId);
    }
}
