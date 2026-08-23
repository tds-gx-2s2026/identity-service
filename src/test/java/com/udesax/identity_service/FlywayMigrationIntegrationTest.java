package com.udesax.identity_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class FlywayMigrationIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:18-alpine"));

    @Test
    void aplicaTodasLasMigracionesEnUnaBaseVaciaYNoLasReaplica() {
        try (ConfigurableApplicationContext firstContext = startApplication()) {
            assertThat(firstContext.isActive()).isTrue();
            assertMigrationState(firstContext);
        }

        try (ConfigurableApplicationContext secondContext = startApplication()) {
            assertThat(secondContext.isActive()).isTrue();
            assertMigrationState(secondContext);
        }
    }

    private ConfigurableApplicationContext startApplication() {
        return new SpringApplicationBuilder(IdentityServiceApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword(),
                        "--spring.jpa.hibernate.ddl-auto=validate",
                        "--spring.flyway.enabled=true");
    }

    private void assertMigrationState(ConfigurableApplicationContext context) {
        JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);

        Integer appliedMigrations = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success",
                Integer.class);
        Integer usersTable = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_name = 'users'",
                Integer.class);

        assertThat(appliedMigrations).isEqualTo(3);
        assertThat(usersTable).isEqualTo(1);

        Integer profileColumns = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'users' "
                        + "AND column_name IN ('bio', 'avatar_key', 'header_key', "
                        + "'failed_password_change_attempts')",
                Integer.class);
        assertThat(profileColumns).isEqualTo(4);
    }
}
