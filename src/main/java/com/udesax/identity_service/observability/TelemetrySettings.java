package com.udesax.identity_service.observability;

import java.net.URI;
import org.springframework.core.env.Environment;

record TelemetrySettings(String endpoint, String authorization, double ratio, String environment, String version) {
    static TelemetrySettings from(Environment env) {
        if (!"true".equals(env.getProperty("OTEL_ENABLED"))) {
            return null;
        }
        String endpoint = env.getProperty("OTEL_EXPORTER_OTLP_ENDPOINT", "");
        try {
            URI uri = URI.create(endpoint);
            if (!"https".equals(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || uri.getPort() == 0
                    || uri.getPort() > 65535) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Endpoint OTLP inválido");
        }
        String authorization = env.getProperty("OTEL_EXPORTER_OTLP_AUTHORIZATION", "");
        if (!authorization.matches("^Basic [A-Za-z0-9+/]+=*$")) {
            throw new IllegalArgumentException("Autorización OTLP inválida");
        }
        double ratio;
        try {
            ratio = Double.parseDouble(env.getProperty("OTEL_TRACES_SAMPLER_ARG", "1"));
            if (!Double.isFinite(ratio) || ratio < 0 || ratio > 1) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("Ratio OTLP inválido");
        }
        return new TelemetrySettings(
                endpoint.replaceAll("/+$", ""),
                authorization,
                ratio,
                env.getProperty("OTEL_DEPLOYMENT_ENVIRONMENT", "production"),
                env.getProperty("APP_VERSION", "unknown"));
    }

    @Override
    public String toString() {
        return "TelemetrySettings[redacted]";
    }
}
