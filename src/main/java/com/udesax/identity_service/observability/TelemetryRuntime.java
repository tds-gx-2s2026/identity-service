package com.udesax.identity_service.observability;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.exporter.otlp.http.logs.OtlpHttpLogRecordExporter;
import io.opentelemetry.exporter.otlp.http.metrics.OtlpHttpMetricExporter;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.SdkLoggerProvider;
import io.opentelemetry.sdk.logs.export.BatchLogRecordProcessor;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.export.MetricExporter;
import io.opentelemetry.sdk.metrics.export.PeriodicMetricReader;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import io.opentelemetry.sdk.trace.samplers.Sampler;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;

final class TelemetryRuntime implements AutoCloseable {
    static final String SERVICE = "identity-service";
    static final ContextKey<String> REQUEST_ID = ContextKey.named("identity.request-id");
    static final List<Double> BUCKETS = List.of(0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0);
    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    final OpenTelemetrySdk sdk;
    final LongCounter requests;
    final DoubleHistogram duration;
    private final Consumer<String> stdout;

    TelemetryRuntime(TelemetrySettings settings) {
        this(
                settings,
                OtlpHttpSpanExporter.builder()
                        .setEndpoint(settings.endpoint() + "/v1/traces")
                        .addHeader("Authorization", settings.authorization())
                        .setTimeout(TIMEOUT)
                        .build(),
                OtlpHttpMetricExporter.builder()
                        .setEndpoint(settings.endpoint() + "/v1/metrics")
                        .addHeader("Authorization", settings.authorization())
                        .setTimeout(TIMEOUT)
                        .build(),
                OtlpHttpLogRecordExporter.builder()
                        .setEndpoint(settings.endpoint() + "/v1/logs")
                        .addHeader("Authorization", settings.authorization())
                        .setTimeout(TIMEOUT)
                        .build(),
                System.out::println);
    }

    TelemetryRuntime(
            TelemetrySettings settings,
            SpanExporter spans,
            MetricExporter metrics,
            LogRecordExporter logs,
            Consumer<String> stdout) {
        this.stdout = stdout;
        Resource resource = Resource.create(Attributes.builder()
                .put("service.name", SERVICE)
                .put("service.version", settings.version())
                .put("deployment.environment.name", settings.environment())
                .build());
        SdkTracerProvider traces = SdkTracerProvider.builder()
                .setResource(resource)
                .setSampler(Sampler.parentBased(Sampler.traceIdRatioBased(settings.ratio())))
                .addSpanProcessor(BatchSpanProcessor.builder(spans)
                        .setMaxQueueSize(512)
                        .setMaxExportBatchSize(64)
                        .setScheduleDelay(Duration.ofSeconds(1))
                        .setExporterTimeout(TIMEOUT)
                        .build())
                .build();
        SdkMeterProvider meters = SdkMeterProvider.builder()
                .setResource(resource)
                .registerMetricReader(PeriodicMetricReader.builder(metrics)
                        .setInterval(Duration.ofSeconds(60))
                        .build())
                .build();
        SdkLoggerProvider loggers = SdkLoggerProvider.builder()
                .setResource(resource)
                .addLogRecordProcessor(BatchLogRecordProcessor.builder(logs)
                        .setMaxQueueSize(512)
                        .setMaxExportBatchSize(64)
                        .setScheduleDelay(Duration.ofSeconds(1))
                        .setExporterTimeout(TIMEOUT)
                        .build())
                .build();
        sdk = OpenTelemetrySdk.builder()
                .setTracerProvider(traces)
                .setMeterProvider(meters)
                .setLoggerProvider(loggers)
                .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                .build();
        var meter = sdk.getMeter("udesa-x.identity");
        requests = meter.counterBuilder("http.server.requests").build();
        duration = meter.histogramBuilder("http.server.request.duration")
                .setUnit("s")
                .setExplicitBucketBoundariesAdvice(BUCKETS)
                .build();
    }

    static Map<String, Object> fields(long timestamp, String level, String message, Span span) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("timestamp", Instant.ofEpochMilli(timestamp).toString());
        fields.put("level", level);
        fields.put("service", SERVICE);
        fields.put("msg", message);
        var sc = span.getSpanContext();
        if (sc.isValid()) {
            fields.put("trace_id", sc.getTraceId());
            fields.put("span_id", sc.getSpanId());
        }
        return fields;
    }

    void emit(Map<String, Object> fields, Span span) {
        emit(fields, fields, span);
    }

    void emit(Map<String, Object> stdoutFields, Map<String, Object> fields, Span span) {
        stdout.accept(json(stdoutFields));
        String payload = json(fields);
        AttributesBuilder attributes = Attributes.builder();
        fields.forEach((key, value) -> {
            if (value instanceof Boolean flag) {
                attributes.put(key, flag);
            } else if (value instanceof Number number) {
                attributes.put(key, number.longValue());
            } else {
                attributes.put(key, value.toString());
            }
        });
        String level = fields.get("level").toString();
        sdk.getLogsBridge()
                .get("udesa-x.identity")
                .logRecordBuilder()
                .setBody(payload)
                .setContext(Context.root().with(span))
                .setAllAttributes(attributes.build())
                .setSeverity(
                        "error".equals(level) ? Severity.ERROR : "warn".equals(level) ? Severity.WARN : Severity.INFO)
                .setSeverityText(level)
                .emit();
    }

    static String json(Map<String, Object> fields) {
        return JSON.writeValueAsString(fields);
    }

    void flush() {
        CompletableResultCode.ofAll(List.of(
                        sdk.getSdkTracerProvider().forceFlush(),
                        sdk.getSdkMeterProvider().forceFlush(),
                        sdk.getSdkLoggerProvider().forceFlush()))
                .join(5, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        ContractLogAppender.detach(this);
        CompletableResultCode.ofAll(List.of(
                        sdk.getSdkTracerProvider().shutdown(),
                        sdk.getSdkMeterProvider().shutdown(),
                        sdk.getSdkLoggerProvider().shutdown()))
                .join(5, TimeUnit.SECONDS);
    }
}
