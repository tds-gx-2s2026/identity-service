package com.udesax.identity_service.observability;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthenticatedSession;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import jakarta.servlet.Filter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.autoconfigure.WebMvcObservationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class TelemetryConfigurationTest {
    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(
                    AutoConfigurations.of(ObservationAutoConfiguration.class, WebMvcObservationAutoConfiguration.class))
            .withUserConfiguration(TelemetryConfiguration.class, Web.class, SecurityConfig.class)
            .withBean(AccessTokenValidationService.class, () -> {
                AccessTokenValidationService service = mock(AccessTokenValidationService.class);
                when(service.validate("fake-token"))
                        .thenReturn(new AuthenticatedSession(UUID.randomUUID(), Role.USER, UUID.randomUUID()));
                return service;
            });

    @Test
    void defaultAndFalseDoNotInitializeTelemetryAndApplicationStillServes() {
        for (String enabled : new String[] {"", "false", "TRUE"}) {
            runner.withPropertyValues("OTEL_ENABLED=" + enabled).run(context -> {
                assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(TelemetryRuntime.class)
                        .doesNotHaveBean(HttpTelemetry.class)
                        .doesNotHaveBean("telemetryClients");
                MockMvcBuilders.webAppContextSetup(context)
                        .build()
                        .perform(get("/auth/test/123"))
                        .andExpect(status().isOk())
                        .andExpect(header().doesNotExist("X-Request-Id"));
            });
        }
    }

    @Test
    void enabledNativeFilterWrapsRealSecurityChainAndMvcRoutes() {
        InMemorySpanExporter spans = InMemorySpanExporter.create();
        InMemoryMetricExporter metrics = InMemoryMetricExporter.create();
        InMemoryLogRecordExporter logs = InMemoryLogRecordExporter.create();
        List<String> output = new ArrayList<>();
        TelemetryRuntime runtime = new TelemetryRuntime(
                TelemetrySettings.from(TelemetrySettingsTest.valid()), spans, metrics, logs, output::add);
        runner.withPropertyValues("OTEL_ENABLED=true")
                .withBean(TelemetryRuntime.class, () -> runtime)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var requestIds = (FilterRegistrationBean<?>) context.getBean("requestIds");
                    var observation = (FilterRegistrationBean<?>) context.getBean("webMvcObservationFilter");
                    assertThat(requestIds.getOrder()).isLessThan(observation.getOrder());
                    var mvc = MockMvcBuilders.webAppContextSetup(context)
                            .addFilters(
                                    requestIds.getFilter(),
                                    observation.getFilter(),
                                    context.getBean("springSecurityFilterChain", Filter.class))
                            .build();
                    mvc.perform(get("/auth/test/123")).andExpect(status().isOk());
                    mvc.perform(get("/internal/users/123")).andExpect(status().isUnauthorized());
                    mvc.perform(get("/admin/users/123").header("Authorization", "Bearer fake-token"))
                            .andExpect(status().isForbidden());
                    mvc.perform(get("/auth/missing/private-id")).andExpect(status().isNotFound());
                    runtime.flush();
                    assertThat(spans.getFinishedSpanItems())
                            .extracting(s -> s.getName())
                            .containsExactly("GET /auth/test/{id}", "GET unmatched", "GET unmatched", "GET unmatched");
                    assertThat(output).hasSize(4);
                    assertThat(output.get(3))
                            .contains("\"status\":404", "\"route\":\"unmatched\"")
                            .doesNotContain("private-id");
                    RestTemplate template = context.getBean(RestTemplate.class);
                    assertThat(template.getObservationRegistry()).isSameAs(context.getBean(ObservationRegistry.class));
                    assertThat(context.getBean(DataSource.class)).isInstanceOf(TelemetryDataSource.class);
                    var filter = context.getBean(
                            "httpMetricsFilter", io.micrometer.core.instrument.config.MeterFilter.class);
                    SimpleMeterRegistry micrometer = new SimpleMeterRegistry();
                    micrometer.config().meterFilter(filter);
                    micrometer.timer("http.server.requests").record(java.time.Duration.ofMillis(1));
                    assertThat(micrometer.getMeters()).isEmpty();
                });
        runtime.close();
    }

    @Test
    void validatesAtStartupAndProductionExportersAreCreatedOnlyWhenEnabled() {
        runner.withPropertyValues("OTEL_ENABLED=true", "OTEL_EXPORTER_OTLP_ENDPOINT=http://secret.invalid")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasStackTraceContaining("Endpoint OTLP inválido")
                        .hasStackTraceContaining("telemetryRuntime"));
        try (var runtime = new TelemetryConfiguration().telemetryRuntime(TelemetrySettingsTest.valid())) {
            assertThat(runtime.sdk.getPropagators().getTextMapPropagator().fields())
                    .containsExactlyInAnyOrder("traceparent", "tracestate");
        }
    }

    @Test
    void realHikariPoolStillClosesAfterWrapping() {
        var pool = new java.util.concurrent.atomic.AtomicReference<com.zaxxer.hikari.HikariDataSource>();
        try (var runtime = new TelemetryRuntime(
                TelemetrySettings.from(TelemetrySettingsTest.valid()),
                InMemorySpanExporter.create(),
                InMemoryMetricExporter.create(),
                InMemoryLogRecordExporter.create(),
                value -> {})) {
            new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(
                            ObservationAutoConfiguration.class,
                            org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration.class))
                    .withUserConfiguration(TelemetryConfiguration.class)
                    .withBean(TelemetryRuntime.class, () -> runtime)
                    .withPropertyValues(
                            "OTEL_ENABLED=true", "spring.datasource.url=jdbc:postgresql://database.invalid/test")
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        var source = context.getBean(DataSource.class);
                        assertThat(source).isInstanceOf(TelemetryDataSource.class);
                        pool.set(source.unwrap(com.zaxxer.hikari.HikariDataSource.class));
                        assertThat(pool.get().isClosed()).isFalse();
                    });
            assertThat(pool.get().isClosed()).isTrue();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    static class Web {
        @Bean
        org.springframework.web.servlet.config.annotation.WebMvcConfigurer staticResources() {
            return new org.springframework.web.servlet.config.annotation.WebMvcConfigurer() {
                @Override
                public void addResourceHandlers(
                        org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry registry) {
                    registry.addResourceHandler("/**").addResourceLocations("classpath:/static/");
                }
            };
        }

        @Bean
        Endpoints endpoints() {
            return new Endpoints();
        }

        @Bean
        DataSource dataSource() {
            return mock(DataSource.class);
        }

        @Bean
        RestTemplate restTemplate() {
            return new RestTemplate();
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @RestController
    static class Endpoints {
        @GetMapping("/auth/test/{id}")
        String example() {
            return "ok";
        }
    }
}
