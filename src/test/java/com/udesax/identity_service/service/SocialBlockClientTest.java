package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.udesax.identity_service.dto.BlockedIdsResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class SocialBlockClientTest {

    @Mock
    RestTemplate restTemplate;

    SocialBlockClient client;

    @BeforeEach
    void setUp() {
        client = new SocialBlockClient(restTemplate);
        ReflectionTestUtils.setField(client, "socialServiceBaseUrl", "http://social:8001");
        ReflectionTestUtils.setField(client, "internalApiKey", "test-key");
    }

    @Test
    void returnsBlockedIds() {
        UUID viewer = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        when(restTemplate.exchange(
                        eq("http://social:8001/internal/users/" + viewer + "/blocked-ids"),
                        eq(HttpMethod.GET),
                        any(HttpEntity.class),
                        eq(BlockedIdsResponse.class)))
                .thenReturn(ResponseEntity.ok(new BlockedIdsResponse(List.of(blocked), false)));

        assertThat(client.blockedIdsFor(viewer)).containsExactly(blocked);
    }

    @Test
    void failsClosedWhenSocialIsUnreachable() {
        UUID viewer = UUID.randomUUID();
        when(restTemplate.exchange(
                        any(String.class), eq(HttpMethod.GET), any(), eq(BlockedIdsResponse.class)))
                .thenThrow(new ResourceAccessException("timeout"));

        assertThatThrownBy(() -> client.blockedIdsFor(viewer))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503");
    }

    @Test
    void failsClosedOnMalformedBody() {
        UUID viewer = UUID.randomUUID();
        when(restTemplate.exchange(
                        any(String.class), eq(HttpMethod.GET), any(), eq(BlockedIdsResponse.class)))
                .thenReturn(ResponseEntity.ok(null));

        assertThatThrownBy(() -> client.blockedIdsFor(viewer))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void failsClosedOnNon2xx() {
        UUID viewer = UUID.randomUUID();
        // El cuerpo va presente y bien formado a proposito: si no, un 500 con
        // .build() (equivalente a .body(null)) colaria por la rama de cuerpo
        // nulo y este test no estaria probando el chequeo de status code.
        when(restTemplate.exchange(
                        any(String.class), eq(HttpMethod.GET), any(), eq(BlockedIdsResponse.class)))
                .thenReturn(
                        ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                                .body(new BlockedIdsResponse(List.of(), false)));

        assertThatThrownBy(() -> client.blockedIdsFor(viewer))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void failsClosedWhenBlockedIdsIsNull() {
        UUID viewer = UUID.randomUUID();
        // Cuerpo no nulo pero con blockedIds nulo: distinto del caso de
        // cuerpo nulo, cubre la tercera rama del OR por separado.
        when(restTemplate.exchange(
                        any(String.class), eq(HttpMethod.GET), any(), eq(BlockedIdsResponse.class)))
                .thenReturn(ResponseEntity.ok(new BlockedIdsResponse(null, false)));

        assertThatThrownBy(() -> client.blockedIdsFor(viewer))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void failsClosedAndWarnsWhenTruncated() {
        UUID viewer = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        when(restTemplate.exchange(
                        any(String.class), eq(HttpMethod.GET), any(), eq(BlockedIdsResponse.class)))
                .thenReturn(ResponseEntity.ok(new BlockedIdsResponse(List.of(blocked), true)));

        // Con truncated=true sabemos que faltan bloqueos: filtrar con el set
        // parcial dejaria ver a los bloqueados mas viejos. El warn se afirma
        // porque es la unica senal operativa de por que ese viewer recibe 503.
        Logger logger = (Logger) LoggerFactory.getLogger(SocialBlockClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatThrownBy(() -> client.blockedIdsFor(viewer))
                    .isInstanceOfSatisfying(
                            ResponseStatusException.class,
                            exception -> assertThat(exception.getStatusCode())
                                    .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertThat(appender.list)
                .anySatisfy(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.WARN);
                    assertThat(event.getFormattedMessage()).contains("truncado", viewer.toString());
                });
    }

    @Test
    void doesNotWarnWhenTheResponseIsNotTruncated() {
        UUID viewer = UUID.randomUUID();
        when(restTemplate.exchange(
                        any(String.class), eq(HttpMethod.GET), any(), eq(BlockedIdsResponse.class)))
                .thenReturn(ResponseEntity.ok(new BlockedIdsResponse(List.of(), false)));

        Logger logger = (Logger) LoggerFactory.getLogger(SocialBlockClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            client.blockedIdsFor(viewer);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertThat(appender.list).noneMatch(event -> event.getLevel() == Level.WARN);
    }
}
