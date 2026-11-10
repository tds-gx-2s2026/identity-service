package com.udesax.identity_service.observability;

import static org.assertj.core.api.Assertions.*;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ContractLogAppenderTest {
    @Test
    void stdoutKeepsDiagnosticsWhileOtlpUsesTemplatesAndFrameworkFallback() {
        List<String> output = new ArrayList<>();
        var logs = InMemoryLogRecordExporter.create();
        try (var runtime = new TelemetryRuntime(
                TelemetrySettings.from(TelemetrySettingsTest.valid()),
                InMemorySpanExporter.create(),
                InMemoryMetricExporter.create(),
                logs,
                output::add)) {
            ContractLogAppender.attach(runtime);
            ContractLogAppender appender = new ContractLogAppender();
            appender.start();
            var span = runtime.sdk.getTracer("test").spanBuilder("test").startSpan();
            try (Scope scope = span.makeCurrent()) {
                appender.doAppend(event("com.udesax.identity_service.service.Example", "Falla para {}: {}"));
                appender.doAppend(event(
                        "org.hibernate.engine.jdbc.spi.SqlExceptionHelper", "Key (email)=(private@example.invalid)"));
                appender.doAppend(event("io.opentelemetry.sdk", "secret-token"));
                appender.doAppend(event("okhttp3.client", "secret-token"));
            } finally {
                span.end();
            }
            appender.doAppend(event("com.udesax.identity_service.service.Example", "No hay span {}"));
            runtime.flush();
            assertThat(output).hasSize(3);
            assertThat(output.get(0))
                    .contains(
                            "\"msg\":\"Falla para private@example.invalid: secret-token\"",
                            "\"trace_id\":\"" + span.getSpanContext().getTraceId(),
                            "\"span_id\":\"" + span.getSpanContext().getSpanId());
            assertThat(output.get(1)).contains("\"msg\":\"Key (email)=(private@example.invalid)\"");
            assertThat(output.get(2)).doesNotContain("trace_id", "span_id");
            var json = JsonMapper.builder().build();
            for (String line : output) {
                var fields = json.readTree(line);
                assertThat(fields.get("timestamp").asText()).isEqualTo("1970-01-01T00:00:00Z");
                assertThat(fields.get("level").asText()).isEqualTo("error");
                assertThat(fields.get("service").asText()).isEqualTo("identity-service");
                assertThat(fields.get("error").asText())
                        .contains(
                                "java.lang.IllegalArgumentException: private-exception password",
                                "Caused by: java.lang.IllegalStateException: private-cause",
                                "\tat " + ContractLogAppenderTest.class.getName());
                assertThat(fields.has("email")).isFalse();
            }
            var records = logs.getFinishedLogRecordItems();
            assertThat(records).hasSize(3);
            assertThat(records.get(0).getSpanContext()).isEqualTo(span.getSpanContext());
            assertThat(records.get(0).getBodyValue().asString()).contains("\"msg\":\"Falla para {}: {}\"");
            assertThat(records.get(1).getBodyValue().asString()).contains("\"msg\":\"Framework log\"");
            for (var record : records) {
                assertThat(json.readTree(record.getBodyValue().asString()).has("error"))
                        .isFalse();
                assertThat(record.getAttributes().asMap()).doesNotContainKey(AttributeKey.stringKey("error"));
            }
            assertThat(records.toString())
                    .doesNotContain(
                            "private@example.invalid",
                            "secret-token",
                            "private-exception",
                            "private-cause",
                            "password",
                            "throwable",
                            "stack",
                            "email");
        }
    }

    @Test
    void stdoutKeepsDiagnosticsWithoutTelemetryAndNullMessageIsSafe() {
        PrintStream previous = System.out;
        var output = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(output));
            ContractLogAppender appender = new ContractLogAppender();
            appender.start();
            appender.doAppend(event("com.udesax.identity_service.Example", "Mensaje {}"));
            appender.doAppend(event("org.springframework.boot.SpringApplication", "Falla para {}: {}"));
            appender.doAppend(event("com.udesax.identity_service.Example", null, null));
            assertThat(output.toString())
                    .contains(
                            "\"service\":\"identity-service\"",
                            "\"msg\":\"Mensaje private@example.invalid\"",
                            "\"msg\":\"Falla para private@example.invalid: secret-token\"",
                            "\"msg\":null",
                            "private-exception password",
                            "private-cause");
            assertThat(output.toString()).doesNotContain("trace_id", "span_id");
            var lines = output.toString().lines().toList();
            assertThat(lines).hasSize(3);
            assertThat(JsonMapper.builder().build().readTree(lines.get(2)).has("error"))
                    .isFalse();
        } finally {
            System.setOut(previous);
        }
    }

    private static LoggingEvent event(String logger, String message) {
        return event(
                logger,
                message,
                new IllegalArgumentException("private-exception password", new IllegalStateException("private-cause")));
    }

    private static LoggingEvent event(String logger, String message, Throwable throwable) {
        var event = new LoggingEvent();
        event.setLoggerName(logger);
        event.setMessage(message);
        event.setArgumentArray(new Object[] {"private@example.invalid", "secret-token"});
        if (throwable != null) {
            event.setThrowableProxy(new ThrowableProxy(throwable));
        }
        event.setLevel(Level.ERROR);
        event.setTimeStamp(0);
        event.setMDCPropertyMap(java.util.Map.of("email", "private@example.invalid"));
        return event;
    }
}
