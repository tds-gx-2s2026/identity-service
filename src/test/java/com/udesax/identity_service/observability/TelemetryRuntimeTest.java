package com.udesax.identity_service.observability;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.metrics.data.AggregationTemporality;
import io.opentelemetry.sdk.metrics.export.MetricExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.ServerHttpObservationFilter;

class TelemetryRuntimeTest {
    @Test
    void unavailableExportersDoNotBlockBusinessAndShutdownHasOneFiveSecondDeadline() throws Exception {
        var traces = mock(SpanExporter.class);
        var metrics = mock(MetricExporter.class, CALLS_REAL_METHODS);
        var logs = mock(LogRecordExporter.class);
        when(traces.export(anyCollection())).thenReturn(CompletableResultCode.ofFailure());
        when(metrics.export(anyCollection())).thenReturn(CompletableResultCode.ofFailure());
        when(logs.export(anyCollection())).thenReturn(CompletableResultCode.ofFailure());
        when(metrics.getAggregationTemporality(any())).thenReturn(AggregationTemporality.CUMULATIVE);
        when(traces.shutdown()).thenReturn(new CompletableResultCode());
        when(metrics.shutdown()).thenReturn(new CompletableResultCode());
        when(logs.shutdown()).thenReturn(new CompletableResultCode());
        var runtime = new TelemetryRuntime(
                TelemetrySettings.from(TelemetrySettingsTest.valid()), traces, metrics, logs, value -> {});
        var registry = io.micrometer.observation.ObservationRegistry.create();
        var telemetry = new HttpTelemetry(runtime);
        telemetry.configure(registry);
        org.junit.jupiter.api.Assertions.assertTimeout(Duration.ofSeconds(1), () -> {
            var request = HttpTelemetryTest.request("GET", "/users/123");
            var response = new MockHttpServletResponse();
            telemetry
                    .requestIds()
                    .doFilter(
                            request,
                            response,
                            (req, res) -> new ServerHttpObservationFilter(registry)
                                    .doFilter(req, res, (r, s) -> response.setStatus(204)));
            assertThat(response.getStatus()).isEqualTo(204);
        });
        long start = System.nanoTime();
        runtime.close();
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertThat(elapsed).isBetween(4800L, 5700L);
        verify(traces, timeout(1000)).shutdown();
        verify(logs, timeout(1000)).shutdown();
        verify(metrics, timeout(1000)).shutdown();
    }
}
