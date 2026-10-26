package com.udesax.identity_migration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

class MigrationApplicationTest {
    private static final String[] DISABLED = {
        "--spring.config.import=",
        "--spring.flyway.enabled=false",
        "--spring.datasource.url=jdbc:postgresql://unused.invalid/unused",
        "--app.admin.bootstrap.email=invalid",
        "--app.media.storage=s3"
    };

    @Test
    void contextoSoloIncluyeInfraestructuraDeMigracionSinServiciosNiWeb() {
        try (ConfigurableApplicationContext context = MigrationApplication.run(DISABLED)) {
            assertThat(context.getClass().getName()).doesNotContain("WebServer");
            assertThat(context.getBeanDefinitionNames())
                    .noneMatch(name -> name.equals("entityManagerFactory")
                            || name.equals("taskScheduler")
                            || name.equals("mailSender")
                            || name.equals("s3Client")
                            || name.equals("superAdminBootstrap")
                            || name.equals("identityServiceApplication")
                            || name.endsWith("Service")
                            || name.endsWith("Controller")
                            || name.endsWith("Repository"));
            assertThat(context.isActive()).isTrue();
        }
    }

    @Test
    void mainTerminaLuegoDeCerrarElContexto() {
        MigrationApplication.main(DISABLED);
    }
}
