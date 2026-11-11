package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("integration")
class FlywayMigrationIntegrationTest {

    // El Postgres lo provee el entorno (servicio `postgres` de docker-compose).
    // La app usa DB_* y el reset usa SPRING_FLYWAY_* del migrador. Los defaults
    // apuntan al compose local. Cada caso borra y recrea su esquema.
    private static String jdbcUrl() {
        String explicit = System.getenv("DATABASE_URL");
        if (explicit != null && !explicit.isBlank()) {
            return explicit;
        }
        return "jdbc:postgresql://" + envOrDefault("DB_HOST", "localhost")
                + ":" + envOrDefault("DB_PORT", "5432")
                + "/" + envOrDefault("DB_NAME", "identity_db");
    }

    private static String dbUsername() {
        return envOrDefault("DB_USERNAME", "identity_app");
    }

    private static String dbPassword() {
        return envOrDefault("DB_PASSWORD", "identity_app_dev");
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? fallback : value;
    }

    @BeforeEach
    void resetSchema() throws Exception {
        try (var connection = DriverManager.getConnection(
                        jdbcUrl(),
                        envOrDefault("SPRING_FLYWAY_USER", "identity_owner"),
                        envOrDefault("SPRING_FLYWAY_PASSWORD", "identity_owner_dev"));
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
    void v11ReparaUnicodeLegacySinDesescaparHtmlNiTocarTextoSano() {
        UUID legacyId = UUID.randomUUID();
        UUID plainId = UUID.randomUUID();
        UUID nullId = UUID.randomUUID();
        try (ConfigurableApplicationContext versionTen = new SpringApplicationBuilder(IdentityServiceApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + jdbcUrl(),
                        "--spring.datasource.username=" + dbUsername(),
                        "--spring.datasource.password=" + dbPassword(),
                        "--spring.jpa.hibernate.ddl-auto=none",
                        "--spring.flyway.target=10",
                        "--app.deletion.reconcile-enabled=false",
                        "--app.privacy.reconcile-enabled=false")) {
            JdbcTemplate jdbc = versionTen.getBean(JdbcTemplate.class);
            String insert =
                    "INSERT INTO users (id, email, password_hash, username, username_normalized, display_name, bio) "
                            + "VALUES (?, ?, 'hash', ?, ?, ?, ?)";
            jdbc.update(
                    insert,
                    legacyId,
                    "legacy@udesa.edu.ar",
                    "@legacy",
                    "@legacy",
                    "Ana L&oacute;pez Mu&ntilde;oz",
                    "&lt;b&gt;Econom&iacute;a&lt;/b&gt; &middot; &amp; &quot;hola&quot; &#39;");
            jdbc.update(
                    insert,
                    plainId,
                    "plain@udesa.edu.ar",
                    "@plain",
                    "@plain",
                    "Lucía Pérez 日本語 😀",
                    "Texto <literal> &amp;eacute; &unknown; &#233;");
            jdbc.update(insert, nullId, "null@udesa.edu.ar", "@null", "@null", null, null);
        }

        // Dos arranques verifican tanto la reparación como que Flyway no la reaplica.
        for (int start = 0; start < 2; start++) {
            try (ConfigurableApplicationContext upgraded = startApplication()) {
                JdbcTemplate jdbc = upgraded.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT display_name FROM users WHERE id = ?", String.class, legacyId))
                        .isEqualTo("Ana López Muñoz");
                assertThat(jdbc.queryForObject("SELECT bio FROM users WHERE id = ?", String.class, legacyId))
                        .isEqualTo("&lt;b&gt;Economía&lt;/b&gt; · &amp; &quot;hola&quot; &#39;");
                assertThat(jdbc.queryForObject("SELECT display_name FROM users WHERE id = ?", String.class, plainId))
                        .isEqualTo("Lucía Pérez 日本語 😀");
                assertThat(jdbc.queryForObject("SELECT bio FROM users WHERE id = ?", String.class, plainId))
                        .isEqualTo("Texto <literal> &amp;eacute; &unknown; &#233;");
                assertThat(jdbc.queryForObject("SELECT display_name FROM users WHERE id = ?", String.class, nullId))
                        .isNull();
                assertThat(jdbc.queryForObject("SELECT bio FROM users WHERE id = ?", String.class, nullId))
                        .isNull();
            }
        }
    }

    @Test
    void v7BackfillsDeletedAtForPreexistingDeletedUsers() {
        UUID deletedUserId = UUID.randomUUID();
        try (ConfigurableApplicationContext preV7 = startApplicationAtVersionSix()) {
            JdbcTemplate jdbc = preV7.getBean(JdbcTemplate.class);
            // Insert a user with status DELETED (pre-V7)
            jdbc.update(
                    "INSERT INTO users (id, email, password_hash, username, username_normalized, status) "
                            + "VALUES (?, ?, ?, ?, ?, ?)",
                    deletedUserId,
                    "deleted@udesa.edu.ar",
                    "hash",
                    "@deleted",
                    "@deleted",
                    "DELETED");
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM users WHERE id = ? AND status = 'DELETED'",
                            new Object[] {deletedUserId},
                            Integer.class))
                    .isEqualTo(1);
        }

        // Upgrade to current version
        try (ConfigurableApplicationContext upgraded = startApplication()) {
            JdbcTemplate jdbc = upgraded.getBean(JdbcTemplate.class);
            // Verify the deleted_at column exists and was backfilled
            Integer backfilledCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE id = ? AND status = 'DELETED' AND deleted_at IS NOT NULL",
                    new Object[] {deletedUserId},
                    Integer.class);
            assertThat(backfilledCount).isEqualTo(1);
            // Verify propagation columns are still NULL (not backfilled)
            Integer socialNull = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE id = ? AND social_propagated_at IS NULL",
                    new Object[] {deletedUserId},
                    Integer.class);
            Integer postNull = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE id = ? AND post_propagated_at IS NULL",
                    new Object[] {deletedUserId},
                    Integer.class);
            assertThat(socialNull).isEqualTo(1);
            assertThat(postNull).isEqualTo(1);
            // V14 (#135): an account deleted before messaging existed has no messages to delete.
            Integer messagingBackfilled = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE id = ? AND messaging_propagated_at IS NOT NULL",
                    new Object[] {deletedUserId},
                    Integer.class);
            assertThat(messagingBackfilled).isEqualTo(1);
        }
    }

    @Test
    void upgradeDesdeV3InvalidaRefreshLegacyYExigeSessionId() {
        UUID userId = UUID.randomUUID();
        try (ConfigurableApplicationContext versionThree = startApplicationAtVersionThree()) {
            JdbcTemplate jdbc = versionThree.getBean(JdbcTemplate.class);
            jdbc.update(
                    "INSERT INTO users (id, email, password_hash, username, username_normalized) "
                            + "VALUES (?, ?, ?, ?, ?)",
                    userId,
                    "legacy@udesa.edu.ar",
                    "hash",
                    "@legacy",
                    "@legacy");
            jdbc.update(
                    "INSERT INTO refresh_tokens "
                            + "(id, user_id, token_hash, expires_at) "
                            + "VALUES (?, ?, ?, CURRENT_TIMESTAMP + INTERVAL '1 day')",
                    UUID.randomUUID(),
                    userId,
                    "legacy-refresh-hash");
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
                        "--spring.datasource.url=" + jdbcUrl(),
                        "--spring.datasource.username=" + dbUsername(),
                        "--spring.datasource.password=" + dbPassword(),
                        "--spring.jpa.hibernate.ddl-auto=validate",
                        "--spring.flyway.enabled=true",
                        "--app.deletion.reconcile-enabled=false",
                        "--app.privacy.reconcile-enabled=false");
    }

    private ConfigurableApplicationContext startApplicationAtVersionThree() {
        return new SpringApplicationBuilder(IdentityServiceApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + jdbcUrl(),
                        "--spring.datasource.username=" + dbUsername(),
                        "--spring.datasource.password=" + dbPassword(),
                        "--spring.jpa.hibernate.ddl-auto=none",
                        "--spring.flyway.enabled=true",
                        "--spring.flyway.target=3",
                        "--app.deletion.reconcile-enabled=false",
                        "--app.privacy.reconcile-enabled=false");
    }

    private ConfigurableApplicationContext startApplicationAtVersionSix() {
        return new SpringApplicationBuilder(IdentityServiceApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + jdbcUrl(),
                        "--spring.datasource.username=" + dbUsername(),
                        "--spring.datasource.password=" + dbPassword(),
                        "--spring.jpa.hibernate.ddl-auto=none",
                        "--spring.flyway.enabled=true",
                        "--spring.flyway.target=6",
                        "--app.deletion.reconcile-enabled=false",
                        "--app.privacy.reconcile-enabled=false");
    }

    private void assertMigrationState(ConfigurableApplicationContext context) {
        JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);

        Integer appliedMigrations =
                jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success", Integer.class);
        Integer usersTable = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_name = 'users'",
                Integer.class);

        assertThat(appliedMigrations).isEqualTo(14);
        assertThat(usersTable).isEqualTo(1);

        Integer suspensionColumns = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'users' "
                        + "AND column_name IN ('suspension_reason', 'suspended_at', 'suspended_by')",
                Integer.class);
        assertThat(suspensionColumns).isEqualTo(3);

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

        Integer adminLockoutColumns = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'users' "
                        + "AND column_name IN ('admin_failed_login_attempts', 'admin_locked_until')",
                Integer.class);
        assertThat(adminLockoutColumns).isEqualTo(2);

        Integer deletionPropagationColumns = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'users' "
                        + "AND column_name IN ('deleted_at', 'social_propagated_at', 'post_propagated_at', "
                        + "'messaging_propagated_at')",
                Integer.class);
        assertThat(deletionPropagationColumns).isEqualTo(4);

        Integer deletionReconcileIndex = jdbc.queryForObject(
                "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'public' "
                        + "AND indexname = 'idx_users_deletion_reconcile'",
                Integer.class);
        assertThat(deletionReconcileIndex).isEqualTo(1);

        Integer pendingFollowsSyncColumn = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'users' "
                        + "AND column_name = 'pending_follows_sync_requested_at' AND is_nullable = 'YES'",
                Integer.class);
        assertThat(pendingFollowsSyncColumn).isEqualTo(1);

        Integer pendingFollowsSyncIndex = jdbc.queryForObject(
                "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'public' "
                        + "AND indexname = 'idx_users_pending_follows_sync'",
                Integer.class);
        assertThat(pendingFollowsSyncIndex).isEqualTo(1);

        Integer temporaryPasswordColumns = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'users' "
                        + "AND ((column_name = 'must_change_password' AND is_nullable = 'NO') "
                        + "OR (column_name = 'temporary_password_expires_at' AND is_nullable = 'YES'))",
                Integer.class);
        assertThat(temporaryPasswordColumns).isEqualTo(2);
    }
}
