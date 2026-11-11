package com.udesax.identity_service.observability;

import static org.assertj.core.api.Assertions.*;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ContractLogAppenderTest {
    @Test
    void stdoutAndOtlpUseTheSameSanitizedTemplatesAndFrameworkFallback() {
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
                            "\"msg\":\"Falla para {}: {}\"",
                            "\"trace_id\":\"" + span.getSpanContext().getTraceId(),
                            "\"span_id\":\"" + span.getSpanContext().getSpanId());
            assertThat(output.get(1)).contains("\"msg\":\"Framework log\"");
            assertThat(output.get(2)).doesNotContain("trace_id", "span_id");
            var json = JsonMapper.builder().build();
            for (int i = 0; i < output.size(); i++) {
                String line = output.get(i);
                var fields = json.readTree(line);
                assertThat(fields.propertyNames())
                        .containsExactlyInAnyOrderElementsOf(
                                i < 2
                                        ? List.of(
                                                "timestamp",
                                                "level",
                                                "service",
                                                "msg",
                                                "logger",
                                                "trace_id",
                                                "span_id",
                                                "error_type")
                                        : List.of("timestamp", "level", "service", "msg", "logger", "error_type"));
                assertThat(fields.get("timestamp").asText()).isEqualTo("1970-01-01T00:00:00Z");
                assertThat(fields.get("level").asText()).isEqualTo("error");
                assertThat(fields.get("service").asText()).isEqualTo("identity-service");
                assertThat(fields.get("logger").asText())
                        .isEqualTo(
                                i == 1
                                        ? "org.hibernate.engine.jdbc.spi.SqlExceptionHelper"
                                        : "com.udesax.identity_service.service.Example");
                assertThat(fields.get("error_type").asText())
                        .isEqualTo("java.lang.IllegalArgumentException > java.lang.IllegalStateException");
            }
            var records = logs.getFinishedLogRecordItems();
            assertThat(records).hasSize(3);
            assertThat(records.get(0).getSpanContext()).isEqualTo(span.getSpanContext());
            assertThat(records.get(0).getBodyValue().asString()).contains("\"msg\":\"Falla para {}: {}\"");
            assertThat(records.get(1).getBodyValue().asString()).contains("\"msg\":\"Framework log\"");
            for (int i = 0; i < records.size(); i++) {
                var record = records.get(i);
                assertThat(record.getBodyValue().asString()).isEqualTo(output.get(i));
                assertThat(record.getAttributes().asMap())
                        .containsEntry(
                                AttributeKey.stringKey("error_type"),
                                "java.lang.IllegalArgumentException > java.lang.IllegalStateException");
            }
            assertThat(output + records.toString())
                    .doesNotContain(
                            "private@example.invalid",
                            "secret-token",
                            "private-exception",
                            "private-cause",
                            "password",
                            "throwable",
                            "stack");
        }
    }

    @Test
    void stdoutIsSanitizedWithoutTelemetryAndNullMessageIsSafe() {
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
                            "\"msg\":\"Mensaje {}\"",
                            "\"msg\":\"Framework log\"",
                            "\"error_type\":\"java.lang.IllegalArgumentException > java.lang.IllegalStateException\"");
            assertThat(output.toString())
                    .doesNotContain(
                            "trace_id",
                            "span_id",
                            "private@example.invalid",
                            "secret-token",
                            "private-exception",
                            "private-cause",
                            "password");
            var lines = output.toString().lines().toList();
            assertThat(lines).hasSize(3);
            var fields = JsonMapper.builder().build().readTree(lines.get(2));
            assertThat(fields.propertyNames())
                    .containsExactlyInAnyOrder("timestamp", "level", "service", "msg", "logger");
            assertThat(fields.get("msg").asText()).isEqualTo("Framework log");
        } finally {
            System.setOut(previous);
        }
    }

    @Test
    void chainedSqlExceptionExposesOnlyTypesAndSafeCodeInBothDestinations() {
        List<String> output = new ArrayList<>();
        var logs = InMemoryLogRecordExporter.create();
        try (var runtime = new TelemetryRuntime(
                TelemetrySettings.from(TelemetrySettingsTest.valid()),
                InMemorySpanExporter.create(),
                InMemoryMetricExporter.create(),
                logs,
                output::add)) {
            ContractLogAppender.attach(runtime);
            var appender = new ContractLogAppender();
            appender.start();
            appender.doAppend(event(
                    "com.udesax.identity_service.Example",
                    "Falla SQL para {}",
                    new IllegalStateException(
                            "private-exception password", new SQLException("private-cause secret-token", "28P01"))));
            runtime.flush();
            assertThat(output).hasSize(1);
            var fields = JsonMapper.builder().build().readTree(output.get(0));
            assertThat(fields.propertyNames())
                    .containsExactlyInAnyOrder(
                            "timestamp", "level", "service", "msg", "logger", "error_type", "error_code");
            assertThat(fields.get("error_type").asText())
                    .isEqualTo("java.lang.IllegalStateException > java.sql.SQLException");
            assertThat(fields.get("error_code").asText()).isEqualTo("28P01");
            assertThat(logs.getFinishedLogRecordItems()).singleElement().satisfies(record -> {
                assertThat(record.getBodyValue().asString()).isEqualTo(output.get(0));
                assertThat(record.getAttributes().asMap())
                        .containsEntry(AttributeKey.stringKey("error_code"), "28P01")
                        .containsEntry(
                                AttributeKey.stringKey("error_type"),
                                "java.lang.IllegalStateException > java.sql.SQLException");
            });
            assertThat(output + logs.getFinishedLogRecordItems().toString())
                    .doesNotContain(
                            "private@example.invalid",
                            "secret-token",
                            "private-exception",
                            "private-cause",
                            "password",
                            "stack");
        }
    }

    @Test
    void errorTypesAreBoundedAndSafeCodeCanComeFromADeeperCause() {
        Throwable cause = new SQLException("private-cause", "28P01");
        for (int i = 0; i < 6; i++) {
            cause = new IllegalStateException("private-exception", cause);
        }
        var fields = stdoutFields(cause);
        assertThat(fields.get("error_type").asText())
                .isEqualTo(String.join(" > ", java.util.Collections.nCopies(5, "java.lang.IllegalStateException")));
        assertThat(fields.get("error_code").asText()).isEqualTo("28P01");
        assertThat(fields.toString()).doesNotContain("private-cause", "private-exception");
    }

    @Test
    void invalidOrMissingSqlStatesAreOmittedAndCyclicCausesTerminate() {
        var root = new SQLException("private-cause", "private-token");
        var outer = new SQLException("private-exception", (String) null, root);
        root.initCause(outer);
        var fields = stdoutFields(outer);
        assertThat(fields.has("error_code")).isFalse();
        assertThat(fields.toString()).doesNotContain("private-token", "private-cause", "private-exception");
    }

    @Test
    void firstValidSqlStateInTheChainWins() {
        var fields = stdoutFields(
                new SQLException("private-exception", "08001", new SQLException("private-cause", "28P01")));
        assertThat(fields.get("error_code").asText()).isEqualTo("08001");
    }

    @Test
    void frameworkUsingApplicationLoggerStillUsesFixedMessage() {
        var event = event("com.udesax.identity_migration.MigrationApplication", "private-framework secret-token", null);
        event.setCallerData(new StackTraceElement[] {
            new StackTraceElement(
                    "org.springframework.boot.StartupInfoLogger", "logStarting", "StartupInfoLogger.java", 1)
        });
        var fields = stdoutFields(event);
        assertThat(fields.get("msg").asText()).isEqualTo("Framework log");
        assertThat(fields.get("logger").asText()).isEqualTo("com.udesax.identity_migration.MigrationApplication");
        assertThat(fields.toString()).doesNotContain("private-framework", "secret-token");
    }

    @Test
    void applicationTemplateSurvivesRealLogbackCallerDetection() {
        PrintStream previous = System.out;
        var output = new ByteArrayOutputStream();
        var context = new LoggerContext();
        try {
            System.setOut(new PrintStream(output));
            var appender = new ContractLogAppender();
            appender.setContext(context);
            appender.start();
            var logger = context.getLogger(ContractLogAppenderTest.class);
            logger.setAdditive(false);
            logger.addAppender(appender);
            logger.error("Falla para {}: {}", "private@example.invalid", "secret-token");
            assertThat(output.toString().lines()).hasSize(1);
            var fields = JsonMapper.builder().build().readTree(output.toString());
            assertThat(fields.get("msg").asText()).isEqualTo("Falla para {}: {}");
            assertThat(fields.get("logger").asText()).isEqualTo(ContractLogAppenderTest.class.getName());
            assertThat(fields.toString()).doesNotContain("private@example.invalid", "secret-token");
        } finally {
            context.stop();
            System.setOut(previous);
        }
    }

    private static tools.jackson.databind.JsonNode stdoutFields(Throwable throwable) {
        return stdoutFields(event("org.springframework.boot.SpringApplication", "private-framework", throwable));
    }

    private static tools.jackson.databind.JsonNode stdoutFields(LoggingEvent event) {
        PrintStream previous = System.out;
        var output = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(output));
            var appender = new ContractLogAppender();
            appender.start();
            appender.doAppend(event);
            assertThat(output.toString().lines()).hasSize(1);
            return JsonMapper.builder().build().readTree(output.toString());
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
        event.setCallerData(new StackTraceElement[] {new StackTraceElement(logger, "emit", "Example.java", 1)});
        event.setArgumentArray(new Object[] {"private@example.invalid", "secret-token"});
        if (throwable != null) {
            event.setThrowableProxy(new ThrowableProxy(throwable));
        }
        event.setLevel(Level.ERROR);
        event.setTimeStamp(0);
        event.setMDCPropertyMap(Map.of("email", "private@example.invalid"));
        return event;
    }
}
