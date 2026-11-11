package com.udesax.identity_service.observability;

import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.observation.ObservationRegistry;
import javax.sql.DataSource;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.micrometer.observation.autoconfigure.ObservationRegistryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
@Conditional(TelemetryConfiguration.Enabled.class)
public class TelemetryConfiguration {
    static final class Enabled implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return "true".equals(context.getEnvironment().getProperty("OTEL_ENABLED"));
        }
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    TelemetryRuntime telemetryRuntime(org.springframework.core.env.Environment environment) {
        TelemetryRuntime runtime = new TelemetryRuntime(TelemetrySettings.from(environment));
        ContractLogAppender.attach(runtime);
        return runtime;
    }

    @Bean
    HttpTelemetry httpTelemetry(TelemetryRuntime runtime) {
        return new HttpTelemetry(runtime);
    }

    @Bean
    ObservationRegistryCustomizer<ObservationRegistry> telemetryObservations(HttpTelemetry telemetry) {
        return telemetry::configure;
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> requestIds(HttpTelemetry telemetry) {
        var registration = new FilterRegistrationBean<>(telemetry.requestIds());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    MeterFilter httpMetricsFilter() {
        return MeterFilter.denyNameStartsWith("http.server");
    }

    @Bean
    static BeanPostProcessor telemetryClients(org.springframework.beans.factory.BeanFactory beans) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) throws BeansException {
                if (bean instanceof DataSource source) {
                    return new TelemetryDataSource(
                            source, beans.getBean(TelemetryRuntime.class).sdk.getTracer("udesa-x.identity.jdbc"));
                }
                if (bean instanceof RestTemplate template) {
                    template.setObservationRegistry(beans.getBean(ObservationRegistry.class));
                }
                return bean;
            }
        };
    }
}
