package com.udesax.identity_service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class FlywayMigrationIntegrationTest {

        @Container
        private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
                        DockerImageName.parse("postgres:18-alpine"));

        @BeforeEach
        void resetSchema() throws Exception {
                try (var connection = DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                                var statement = connection.createStatement()) {
                        statement.execute("DROP SCHEMA public CASCADE");
                        statement.execute("CREATE SCHEMA public");
                }
        }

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

        @Test
        void upgradeDesdeV3InvalidaRefreshLegacyYExigeSessionId() {
                UUID userId = UUID.randomUUID();
                try (ConfigurableApplicationContext versionThree = startApplicationAtVersionThree()) {
                        JdbcTemplate jdbc = versionThree.getBean(JdbcTemplate.class);
                        jdbc.update("INSERT INTO users (id, email, password_hash, username, username_normalized) "
                                        + "VALUES (?, ?, ?, ?, ?)",
                                        userId, "legacy@udesa.edu.ar", "hash", "@legacy", "@legacy");
                        jdbc.update("INSERT INTO refresh_tokens "
                                        + "(id, user_id, token_hash, expires_at) "
                                        + "VALUES (?, ?, ?, CURRENT_TIMESTAMP + INTERVAL '1 day')",
                                        UUID.randomUUID(), userId, "legacy-refresh-hash");
                        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens", Integer.class))
                                        .isEqualTo(1);
                }

                try (ConfigurableApplicationContext upgraded = startApplication()) {
                        JdbcTemplate jdbc = upgraded.getBean(JdbcTemplate.class);
                        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens", Integer.class))
                                        .isZero();
                        assertMigrationState(upgraded);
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

        private ConfigurableApplicationContext startApplicationAtVersionThree() {
                return new SpringApplicationBuilder(IdentityServiceApplication.class)
                                .web(WebApplicationType.NONE)
                                .run(
                                                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                                                "--spring.datasource.username=" + POSTGRES.getUsername(),
                                                "--spring.datasource.password=" + POSTGRES.getPassword(),
                                                "--spring.jpa.hibernate.ddl-auto=none",
                                                "--spring.flyway.enabled=true",
                                                "--spring.flyway.target=3");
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

                assertThat(appliedMigrations).isEqualTo(5);
                assertThat(usersTable).isEqualTo(1);

                Integer authSessionsTable = jdbc.queryForObject(
                                "SELECT COUNT(*) FROM information_schema.tables "
                                                + "WHERE table_schema = 'public' AND table_name = 'auth_sessions'",
                                Integer.class);
                Integer refreshSessionColumn = jdbc.queryForObject(
                                "SELECT COUNT(*) FROM information_schema.columns "
                                                + "WHERE table_schema = 'public' AND table_name = 'refresh_tokens' "
                                                + "AND column_name = 'session_id' AND is_nullable = 'NO'",
                                Integer.class);
                Integer sessionIndexes = jdbc.queryForObject(
                                "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'public' "
                                                + "AND indexname IN ('idx_auth_sessions_user_id', "
                                                + "'idx_auth_sessions_user_active', 'idx_refresh_tokens_session_id', "
                                                + "'idx_refresh_tokens_session_active')",
                                Integer.class);

                assertThat(authSessionsTable).isEqualTo(1);
                assertThat(refreshSessionColumn).isEqualTo(1);
                assertThat(sessionIndexes).isEqualTo(4);

                Integer profileColumns = jdbc.queryForObject(
                                "SELECT COUNT(*) FROM information_schema.columns "
                                                + "WHERE table_schema = 'public' AND table_name = 'users' "
                                                + "AND column_name IN ('bio', 'avatar_key', 'header_key', "
                                                + "'failed_password_change_attempts')",
                                Integer.class);
                assertThat(profileColumns).isEqualTo(4);
        }
}
