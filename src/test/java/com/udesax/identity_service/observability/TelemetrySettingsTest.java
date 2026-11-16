package com.udesax.identity_service.observability;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class TelemetrySettingsTest {
    @Test
    void disabledByDefaultAndOnlyLiteralTrueEnables() {
        for (String enabled : new String[] {"", "false", "TRUE", "1"}) {
            assertThat(TelemetrySettings.from(new MockEnvironment().withProperty("OTEL_ENABLED", enabled)))
                    .isNull();
        }
        assertThat(TelemetrySettings.from(new MockEnvironment())).isNull();
    }

    @Test
    void validatesWithoutDisclosingInputAndUsesContractDefaults() {
        MockEnvironment env = valid();
        TelemetrySettings settings = TelemetrySettings.from(env);
        assertThat(settings.endpoint()).isEqualTo("https://telemetry.invalid/otlp");
        assertThat(settings.ratio()).isEqualTo(1);
        assertThat(settings.version()).isEqualTo("unknown");
        assertThat(settings.environment()).isEqualTo("production");
        assertThat(settings.toString()).doesNotContain("ZmFrZTpmYWtl");
        assertThat(TelemetrySettings.from(valid().withProperty("APP_VERSION", "fake-sha")
                                .withProperty("OTEL_DEPLOYMENT_ENVIRONMENT", "test"))
                        .version())
                .isEqualTo("fake-sha");
        for (String endpoint : new String[] {
            "",
            "http://telemetry.invalid/otlp",
            "https://user:secret@telemetry.invalid/otlp",
            "https://telemetry.invalid/otlp?secret",
            "https://telemetry.invalid/otlp#secret",
            "not a uri",
            "https:///otlp",
            "https://telemetry.invalid:0/otlp"
        }) {
            assertThatThrownBy(
                            () -> TelemetrySettings.from(valid().withProperty("OTEL_EXPORTER_OTLP_ENDPOINT", endpoint)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Endpoint OTLP inválido");
        }
        for (String ratio : new String[] {"NaN", "Infinity", "-0.1", "1.1", "secret", ""}) {
            assertThatThrownBy(() -> TelemetrySettings.from(valid().withProperty("OTEL_TRACES_SAMPLER_ARG", ratio)))
                    .hasMessage("Ratio OTLP inválido");
        }
        for (String authorization : new String[] {"", "Bearer secret", "Basic secret with spaces", "Basic !!!"}) {
            assertThatThrownBy(() -> TelemetrySettings.from(
                            valid().withProperty("OTEL_EXPORTER_OTLP_AUTHORIZATION", authorization)))
                    .hasMessage("Autorización OTLP inválida");
        }
        assertThat(TelemetrySettings.from(valid().withProperty("OTEL_TRACES_SAMPLER_ARG", "0"))
                        .ratio())
                .isZero();
    }

    static MockEnvironment valid() {
        return new MockEnvironment()
                .withProperty("OTEL_ENABLED", "true")
                .withProperty("OTEL_EXPORTER_OTLP_ENDPOINT", "https://telemetry.invalid/otlp/")
                .withProperty("OTEL_EXPORTER_OTLP_AUTHORIZATION", "Basic ZmFrZTpmYWtl");
    }
}
