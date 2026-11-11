package com.udesax.identity_service.observability;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.ServerHttpObservationFilter;
import org.springframework.web.servlet.HandlerMapping;

class HttpTelemetryTest {
    final InMemorySpanExporter spans = InMemorySpanExporter.create();
    final InMemoryMetricExporter metrics = InMemoryMetricExporter.create();
    final InMemoryLogRecordExporter logs = InMemoryLogRecordExporter.create();
    final List<String> stdout = new ArrayList<>();
    final TelemetryRuntime runtime = new TelemetryRuntime(
            TelemetrySettings.from(TelemetrySettingsTest.valid()), spans, metrics, logs, stdout::add);
    final ObservationRegistry registry = ObservationRegistry.create();
    final HttpTelemetry telemetry = new HttpTelemetry(runtime);

    HttpTelemetryTest() {
        telemetry.configure(registry);
    }

    @AfterEach
    void shutdown() {
        runtime.close();
    }

    @Test
    void receivedContextTemplatesDatabaseMetricsAndLogsAreSafe() throws Exception {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        DataSource instrumented = new TelemetryDataSource(source, runtime.sdk.getTracer("test"));
        MockHttpServletRequest request = request("GET", "/users/secret-id");
        String requestId = UUID.randomUUID().toString();
        request.addHeader("traceparent", "00-11111111111111111111111111111111-2222222222222222-01");
        request.addHeader("X-Request-Id", requestId);
        request.addHeader("Authorization", "Bearer private-token");
        request.addHeader("X-Internal-Api-Key", "private-api-key");
        request.addHeader("Cookie", "session=private-cookie");
        request.addHeader("baggage", "email=private@example.invalid");
        request.setQueryString("token=private-token&email=private@example.invalid");
        request.setContent("private-body".getBytes());
        MockHttpServletResponse response = new MockHttpServletResponse();
        telemetry
                .requestIds()
                .doFilter(
                        request,
                        response,
                        (req, res) -> new ServerHttpObservationFilter(registry).doFilter(req, res, (r, s) -> {
                            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/users/{id}");
                            ServerHttpObservationFilter.findObservationContext(request)
                                    .orElseThrow()
                                    .setPathPattern("/users/{id}");
                            try {
                                instrumented
                                        .getConnection()
                                        .prepareStatement("select * from users where email='private@example.invalid'")
                                        .executeQuery();
                            } catch (java.sql.SQLException failure) {
                                throw new jakarta.servlet.ServletException(failure);
                            }
                        }));
        runtime.flush();
        assertThat(response.getHeader("X-Request-Id")).isEqualTo(requestId);
        assertThat(spans.getFinishedSpanItems()).hasSize(2);
        SpanData server = spans.getFinishedSpanItems().stream()
                .filter(s -> s.getKind().name().equals("SERVER"))
                .findFirst()
                .orElseThrow();
        SpanData db = spans.getFinishedSpanItems().stream()
                .filter(s -> s.getName().equals("PostgreSQL"))
                .findFirst()
                .orElseThrow();
        assertThat(server.getName()).isEqualTo("GET /users/{id}");
        assertThat(server.getTraceId()).isEqualTo("11111111111111111111111111111111");
        assertThat(db.getParentSpanId()).isEqualTo(server.getSpanId());
        assertThat(server.getParentSpanId()).isEqualTo("2222222222222222");
        assertThat(logs.getFinishedLogRecordItems()).singleElement().satisfies(log -> {
            assertThat(log.getSpanContext().getSpanId()).isEqualTo(server.getSpanId());
            assertThat(log.getBodyValue().asString()).isEqualTo(stdout.get(0));
            assertThat(log.getAttributes().asMap()).hasSize(12);
        });
        assertThat(stdout.get(0))
                .contains(
                        "\"request_id\":\"" + requestId,
                        "\"trace_sampled\":true",
                        "\"route\":\"/users/{id}\"",
                        "\"duration_ms\":");
        assertThat(metrics.getFinishedMetricItems())
                .extracting(m -> m.getName())
                .containsExactlyInAnyOrder("http.server.requests", "http.server.request.duration");
        for (var metric : metrics.getFinishedMetricItems()) {
            assertThat(metric.getResource().getAttributes().asMap()).hasSize(3);
            assertThat(metric.getData().getPoints()).singleElement().satisfies(p -> {
                assertThat(p.getAttributes().asMap().keySet())
                        .containsExactlyInAnyOrder(
                                AttributeKey.stringKey("http.request.method"),
                                AttributeKey.stringKey("http.route"),
                                AttributeKey.longKey("http.response.status_code"));
                assertThat(p.getAttributes().get(AttributeKey.stringKey("http.request.method")))
                        .isEqualTo("GET");
                assertThat(p.getAttributes().get(AttributeKey.stringKey("http.route")))
                        .isEqualTo("/users/{id}");
                assertThat(p.getAttributes().get(AttributeKey.longKey("http.response.status_code")))
                        .isEqualTo(200L);
            });
            if (metric.getName().equals("http.server.requests")) {
                assertThat(metric.getType().name()).isEqualTo("LONG_SUM");
                assertThat(metric.getUnit()).isEmpty();
                assertThat(metric.getLongSumData().isMonotonic()).isTrue();
                assertThat(metric.getLongSumData().getAggregationTemporality().name())
                        .isEqualTo("CUMULATIVE");
                assertThat(metric.getLongSumData().getPoints())
                        .singleElement()
                        .satisfies(p -> assertThat(p.getValue()).isEqualTo(1));
            } else {
                assertThat(metric.getType().name()).isEqualTo("HISTOGRAM");
                assertThat(metric.getUnit()).isEqualTo("s");
                assertThat(metric.getHistogramData().getPoints())
                        .singleElement()
                        .satisfies(p -> assertThat(p.getBoundaries()).isEqualTo(TelemetryRuntime.BUCKETS));
            }
        }
        String output = spans.getFinishedSpanItems() + " " + metrics.getFinishedMetricItems() + " " + stdout
                + logs.getFinishedLogRecordItems();
        assertThat(output)
                .doesNotContain(
                        "private-token",
                        "private-api-key",
                        "private-cookie",
                        "private@example.invalid",
                        "private-body",
                        "secret-id",
                        "db.statement",
                        "db.query.text",
                        "url.full");
        spans.getFinishedSpanItems()
                .forEach(s -> System.out.println(
                        "CONTRACT_SPAN " + s.getName() + " " + s.getKind() + " " + s.getAttributes()));
        metrics.getFinishedMetricItems()
                .forEach(m -> System.out.println(
                        "CONTRACT_METRIC " + m.getName() + " unit='" + m.getUnit() + "' " + m.getType() + " "
                                + m.getData().getPoints().iterator().next().getAttributes()));
        System.out.println("CONTRACT_LOG " + stdout.get(0));
    }

    @Test
    void securityRejectionsUnknownRoutesErrorsAndProbes() throws Exception {
        for (int status : new int[] {401, 403, 404, 503}) {
            MockHttpServletRequest request = request("GET", "/private/id");
            request.addHeader("X-Request-Id", "invalid-secret");
            MockHttpServletResponse response = new MockHttpServletResponse();
            telemetry
                    .requestIds()
                    .doFilter(
                            request,
                            response,
                            (req, res) -> new ServerHttpObservationFilter(registry)
                                    .doFilter(req, res, (r, s) -> response.setStatus(status)));
            assertThat(UUID.fromString(response.getHeader("X-Request-Id"))).isNotNull();
        }
        MockHttpServletRequest probe = request("GET", "/actuator/health");
        telemetry
                .requestIds()
                .doFilter(
                        probe,
                        new MockHttpServletResponse(),
                        (req, res) -> new ServerHttpObservationFilter(registry).doFilter(req, res, (r, s) -> {}));
        runtime.flush();
        assertThat(spans.getFinishedSpanItems())
                .hasSize(4)
                .allSatisfy(s -> assertThat(s.getName()).isEqualTo("GET unmatched"));
        assertThat(stdout).hasSize(4);
        assertThat(stdout.get(0)).contains("\"level\":\"warn\"");
        assertThat(stdout.get(3)).contains("\"level\":\"error\"");
        assertThat(spans.getFinishedSpanItems()
                        .get(3)
                        .getStatus()
                        .getStatusCode()
                        .name())
                .isEqualTo("ERROR");
    }

    @Test
    void outgoingCallsIncludingParallelCountsContinueContextAndRequestId() throws Exception {
        var template = new org.springframework.web.client.RestTemplate();
        template.setObservationRegistry(registry);
        var remote = org.springframework.test.web.client.MockRestServiceServer.bindTo(template)
                .ignoreExpectOrder(true)
                .build();
        String requestId = UUID.randomUUID().toString();
        for (String endpoint : List.of(
                "https://social.invalid/internal/users/00000000-0000-0000-0000-000000000001/follow-counts",
                "https://post.invalid/internal/users/00000000-0000-0000-0000-000000000001/posts-count")) {
            remote.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(endpoint))
                    .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header(
                            "X-Request-Id", requestId))
                    .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header(
                            "traceparent", org.hamcrest.Matchers.startsWith("00-11111111111111111111111111111111-")))
                    .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist(
                            "baggage"))
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                            "{\"followers\":3,\"postsCount\":4}", org.springframework.http.MediaType.APPLICATION_JSON));
        }
        var counts = new com.udesax.identity_service.service.AdminUserCountsClient(template);
        org.springframework.test.util.ReflectionTestUtils.setField(
                counts, "socialServiceBaseUrl", "https://social.invalid");
        org.springframework.test.util.ReflectionTestUtils.setField(
                counts, "postServiceBaseUrl", "https://post.invalid");
        org.springframework.test.util.ReflectionTestUtils.setField(counts, "internalApiKey", "private-api-key");
        MockHttpServletRequest request = request("GET", "/admin/users/secret-id");
        request.addHeader("traceparent", "00-11111111111111111111111111111111-2222222222222222-01");
        request.addHeader("X-Request-Id", requestId);
        try {
            telemetry
                    .requestIds()
                    .doFilter(
                            request,
                            new MockHttpServletResponse(),
                            (req, res) -> new ServerHttpObservationFilter(registry)
                                    .doFilter(req, res, (r, response) -> {
                                        counts.counts(UUID.fromString("00000000-0000-0000-0000-000000000001"));
                                    }));
            remote.verify();
            runtime.flush();
            var server = spans.getFinishedSpanItems().stream()
                    .filter(s -> s.getKind().name().equals("SERVER"))
                    .findFirst()
                    .orElseThrow();
            assertThat(spans.getFinishedSpanItems()).hasSize(3).allSatisfy(s -> {
                assertThat(s.getTraceId()).isEqualTo(server.getTraceId());
                assertThat(s.getAttributes().toString()).doesNotContain(".invalid", "private-api-key", "00000000");
                if (s.getKind().name().equals("CLIENT")) {
                    assertThat(s.getName()).isEqualTo("HTTP GET");
                    assertThat(s.getParentSpanId()).isEqualTo(server.getSpanId());
                }
            });
        } finally {
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(counts, "shutdown");
        }
    }

    @Test
    void thrownErrorsAndNonstandardMethodsAreSanitized() throws Exception {
        var request = request("TRACE", "/private/email@example.invalid");
        var response = new MockHttpServletResponse();
        assertThatThrownBy(() -> telemetry
                        .requestIds()
                        .doFilter(
                                request,
                                response,
                                (req, res) -> new ServerHttpObservationFilter(registry).doFilter(req, res, (r, s) -> {
                                    throw new jakarta.servlet.ServletException("private-error-token");
                                })))
                .isInstanceOf(jakarta.servlet.ServletException.class);
        runtime.flush();
        assertThat(spans.getFinishedSpanItems()).singleElement().satisfies(s -> {
            assertThat(s.getName()).isEqualTo("_OTHER unmatched");
            assertThat(s.getStatus().getStatusCode().name()).isEqualTo("ERROR");
            assertThat(s.getStatus().getDescription()).isEmpty();
            assertThat(s.getEvents()).isEmpty();
        });
        assertThat(stdout.get(0))
                .contains("\"status\":500", "\"level\":\"error\"")
                .doesNotContain("private-error-token", "email@example.invalid");
    }

    @Test
    void clientFailuresExportOnlyStatus() throws Exception {
        var template = new org.springframework.web.client.RestTemplate();
        template.setObservationRegistry(registry);
        var remote = org.springframework.test.web.client.MockRestServiceServer.bindTo(template)
                .build();
        remote.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                        "https://remote.invalid/?private-token"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withServerError());
        assertThatThrownBy(() -> template.getForEntity("https://remote.invalid/?private-token", String.class))
                .isInstanceOf(org.springframework.web.client.HttpServerErrorException.class);
        runtime.flush();
        assertThat(spans.getFinishedSpanItems()).singleElement().satisfies(s -> {
            assertThat(s.getName()).isEqualTo("HTTP GET");
            assertThat(s.getStatus().getStatusCode().name()).isEqualTo("ERROR");
            assertThat(s.getEvents()).isEmpty();
            assertThat(s.getAttributes().toString()).doesNotContain("private-token", "remote.invalid");
        });
    }

    @Test
    void remoteUnsampledParentStillProducesMetricsAndCorrelatedLogs() throws Exception {
        var request = request("GET", "/users/123");
        request.addHeader("traceparent", "00-11111111111111111111111111111111-2222222222222222-00");
        telemetry
                .requestIds()
                .doFilter(
                        request,
                        new MockHttpServletResponse(),
                        (req, res) -> new ServerHttpObservationFilter(registry).doFilter(req, res, (r, s) -> {}));
        runtime.flush();
        assertThat(spans.getFinishedSpanItems()).isEmpty();
        assertThat(metrics.getFinishedMetricItems()).hasSize(2);
        assertThat(stdout)
                .singleElement()
                .satisfies(s -> assertThat(s).contains("\"trace_sampled\":false", "11111111111111111111111111111111"));
        assertThat(logs.getFinishedLogRecordItems()).singleElement().satisfies(log -> {
            assertThat(log.getSpanContext().getTraceId()).isEqualTo("11111111111111111111111111111111");
            assertThat(log.getSpanContext().isSampled()).isFalse();
        });
    }

    static MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        return request;
    }
}
