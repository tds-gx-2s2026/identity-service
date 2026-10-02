package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Method;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

class PrivacyReconciliationSchedulerWiringTest {

    private static final String KEY = "app.privacy.reconcile-enabled";
    private String saved;

    @Configuration
    @EnableScheduling
    static class Cfg {
        @Bean
        PrivacyReconciliationService privacyReconciliationService() {
            return mock(PrivacyReconciliationService.class);
        }
    }

    @BeforeEach
    void clearSysProp() {
        saved = System.getProperty(KEY);
        System.clearProperty(KEY);
    }

    @AfterEach
    void restoreSysProp() {
        if (saved != null) {
            System.setProperty(KEY, saved);
        }
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(Cfg.class, PrivacyReconciliationScheduler.class)
                .withPropertyValues("app.privacy.reconcile-interval-ms=50");
    }

    @Test
    void habilitadoPorConfiguracionDisparaPeriodicamente() {
        runner().withPropertyValues(KEY + "=true").run(ctx -> {
            assertThat(ctx).hasSingleBean(PrivacyReconciliationScheduler.class);
            PrivacyReconciliationService svc = ctx.getBean(PrivacyReconciliationService.class);
            verify(svc, timeout(3000).atLeast(2)).reconcile();
        });
    }

    @Test
    void sinPropiedadQuedaHabilitadoPorDefecto() {
        runner().run(ctx -> {
            assertThat(ctx).hasSingleBean(PrivacyReconciliationScheduler.class);
            verify(
                            ctx.getBean(PrivacyReconciliationService.class),
                            timeout(3000).atLeastOnce())
                    .reconcile();
        });
    }

    @Test
    void deshabilitadoNoCreaElScheduler() {
        runner().withPropertyValues(KEY + "=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(PrivacyReconciliationScheduler.class));
    }

    @Test
    void metodoDeBarridoTieneScheduledConFixedDelayStringQueReferenciaPropiedad() throws Exception {
        Method method = PrivacyReconciliationScheduler.class.getMethod("reconcilePendingFollowsSync");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedDelayString()).contains("app.privacy.reconcile-interval-ms");
    }
}
