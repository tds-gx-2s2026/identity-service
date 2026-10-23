package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class AdminUserCountsClientTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final String FOLLOW_COUNTS_URL = "http://social:8001/internal/users/" + USER_ID + "/follow-counts";
    private static final String POSTS_COUNT_URL = "http://post:3000/internal/users/" + USER_ID + "/posts-count";

    @Mock
    RestTemplate restTemplate;

    ExecutorService executor;
    AdminUserCountsClient client;
    ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        executor = Executors.newFixedThreadPool(2);
        client = clientWith(executor);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(AdminUserCountsClient.class)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(AdminUserCountsClient.class)).detachAppender(logs);
        executor.shutdownNow();
    }

    @Test
    void pideLosSeguidoresASocialConLaApiKeyInterna() {
        social().thenReturn(ResponseEntity.ok(Map.of("followers", 7, "following", 3)));

        assertThat(client.followersCount(USER_ID)).isEqualTo(7L);

        ArgumentCaptor<HttpEntity> request = ArgumentCaptor.forClass(HttpEntity.class);
        Mockito.verify(restTemplate)
                .exchange(eq(FOLLOW_COUNTS_URL), eq(HttpMethod.GET), request.capture(), eq(Map.class));
        assertThat(request.getValue().getHeaders().getFirst("X-Internal-Api-Key"))
                .isEqualTo("test-key");
    }

    @Test
    void pideLaCantidadDePostsAPost() {
        posts().thenReturn(ResponseEntity.ok(Map.of("postsCount", 12L)));

        assertThat(client.postsCount(USER_ID)).isEqualTo(12L);
    }

    @Test
    void siSocialNoRespondeElContadorQuedaEnNull() {
        social().thenThrow(new ResourceAccessException("timeout"));

        assertThat(client.followersCount(USER_ID)).isNull();
    }

    @Test
    void siPostRespondeConErrorElContadorQuedaEnNullYElLogNoIncluyeElCuerpo() {
        posts().thenThrow(HttpServerErrorException.create(
                HttpStatus.SERVICE_UNAVAILABLE,
                "down",
                HttpHeaders.EMPTY,
                "{\"secret\":\"cuerpo-de-la-respuesta\"}".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8));

        assertThat(client.postsCount(USER_ID)).isNull();

        assertThat(logs.list).hasSize(1);
        String message = logs.list.get(0).getFormattedMessage();
        assertThat(message).contains("503").doesNotContain("cuerpo-de-la-respuesta");
    }

    @Test
    void unCuerpoVacioOMalformadoTambienQuedaEnNull() {
        social().thenReturn(ResponseEntity.ok(null));
        posts().thenReturn(ResponseEntity.ok(Map.of("postsCount", "doce")));

        assertThat(client.followersCount(USER_ID)).isNull();
        assertThat(client.postsCount(USER_ID)).isNull();
    }

    @Test
    void unContadorConDecimalesONegativoSeDescartaEnVezDeRedondearse() {
        social().thenReturn(ResponseEntity.ok(Map.of("followers", 3.7)));
        posts().thenReturn(ResponseEntity.ok(Map.of("postsCount", -1)));

        assertThat(client.followersCount(USER_ID)).isNull();
        assertThat(client.postsCount(USER_ID)).isNull();
    }

    @Test
    void pideLosDosContadoresEnParalelo() {
        // Social no responde hasta que post haya respondido: en serie (social
        // primero) este test se colgaria.
        CountDownLatch postAnswered = new CountDownLatch(1);
        social().thenAnswer(invocation -> {
            assertThat(postAnswered.await(2, TimeUnit.SECONDS)).isTrue();
            return ResponseEntity.ok(Map.of("followers", 7));
        });
        posts().thenAnswer(invocation -> {
            postAnswered.countDown();
            return ResponseEntity.ok(Map.of("postsCount", 12));
        });

        UserActivityCounts counts = assertTimeoutPreemptively(Duration.ofSeconds(3), () -> client.counts(USER_ID));

        assertThat(counts).isEqualTo(new UserActivityCounts(7L, 12L));
    }

    @Test
    void siElExecutorEstaSaturadoPideLosContadoresEnSerie() {
        client = clientWith(command -> {
            throw new RejectedExecutionException("lleno");
        });
        social().thenReturn(ResponseEntity.ok(Map.of("followers", 7)));
        posts().thenReturn(ResponseEntity.ok(Map.of("postsCount", 12)));

        assertThat(client.counts(USER_ID)).isEqualTo(new UserActivityCounts(7L, 12L));
    }

    private AdminUserCountsClient clientWith(java.util.concurrent.Executor countsExecutor) {
        AdminUserCountsClient created = new AdminUserCountsClient(restTemplate, countsExecutor);
        ReflectionTestUtils.setField(created, "socialServiceBaseUrl", "http://social:8001");
        ReflectionTestUtils.setField(created, "postServiceBaseUrl", "http://post:3000");
        ReflectionTestUtils.setField(created, "internalApiKey", "test-key");
        return created;
    }

    private org.mockito.stubbing.OngoingStubbing<ResponseEntity<Map>> social() {
        return when(
                restTemplate.exchange(eq(FOLLOW_COUNTS_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)));
    }

    private org.mockito.stubbing.OngoingStubbing<ResponseEntity<Map>> posts() {
        return when(
                restTemplate.exchange(eq(POSTS_COUNT_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)));
    }
}
