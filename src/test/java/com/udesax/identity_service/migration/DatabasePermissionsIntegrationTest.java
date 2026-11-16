package com.udesax.identity_service.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.udesax.identity_migration.MigrationApplication;
import com.udesax.identity_service.IdentityServiceApplication;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Tag("integration")
class DatabasePermissionsIntegrationTest {
    private final JdbcTemplate owner = jdbc(migrationUser(), migrationPassword());
    private final JdbcTemplate app = jdbc(appUser(), appPassword());

    static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    static String url() {
        return env(
                "DATABASE_URL",
                "jdbc:postgresql://" + env("DB_HOST", "localhost") + ":" + env("DB_PORT", "5432") + "/"
                        + env("DB_NAME", "identity_db"));
    }

    static String appUser() {
        return env("DB_USERNAME", "identity_app");
    }

    static String appPassword() {
        return env("DB_PASSWORD", "identity_app_dev");
    }

    static String migrationUser() {
        return env("SPRING_FLYWAY_USER", "identity_owner");
    }

    static String migrationPassword() {
        return env("SPRING_FLYWAY_PASSWORD", "identity_owner_dev");
    }

    static JdbcTemplate jdbc(String username, String password) {
        return new JdbcTemplate(new DriverManagerDataSource(url(), username, password));
    }

    private Flyway flyway(String role, String... locations) {
        return Flyway.configure()
                .dataSource(url(), migrationUser(), migrationPassword())
                .locations(locations)
                .placeholders(Map.of("application_role", role))
                .load();
    }

    @BeforeEach
    void reset() {
        owner.execute("DROP SCHEMA public CASCADE");
        owner.execute("CREATE SCHEMA public");
    }

    @Test
    void permisosConvergenEnLaUltimaVersionSinMigracionesPendientesYSinTocarAlDueno() {
        Flyway flyway = flyway(appUser(), "classpath:db/migration");
        assertThat(Flyway.configure()
                        .dataSource(url(), migrationUser(), migrationPassword())
                        .locations("classpath:db/migration")
                        .skipDefaultCallbacks(true)
                        .load()
                        .migrate()
                        .migrationsExecuted)
                .isEqualTo(14);
        owner.execute("REVOKE ALL ON ALL TABLES IN SCHEMA public FROM " + appUser());
        owner.execute("GRANT ALL ON SCHEMA public TO " + appUser());
        owner.execute("GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO " + appUser());
        owner.execute("GRANT ALL ON TABLE admin_audit_logs, flyway_schema_history TO " + appUser());
        owner.execute("GRANT UPDATE (description) ON flyway_schema_history TO " + appUser());
        owner.execute("GRANT SELECT ON users TO identity_admin");
        owner.execute("GRANT TEMP ON DATABASE " + env("DB_NAME", "identity_db") + " TO " + appUser());

        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertPermissions();
        assertThatThrownBy(() -> app.execute("UPDATE flyway_schema_history SET description = 'alterado' WHERE false"))
                .rootCause()
                .isInstanceOfSatisfying(
                        SQLException.class, ex -> assertThat(ex.getSQLState()).isEqualTo("42501"));
        assertThat(owner.queryForObject("""
                SELECT count(*) FROM pg_class c, aclexplode(c.relacl) acl
                WHERE c.oid = 'public.users'::regclass
                  AND acl.grantee = 'identity_admin'::regrole AND acl.privilege_type = 'SELECT'
                """, Integer.class)).isEqualTo(1);
        assertThat(owner.queryForObject("SELECT current_user", String.class)).isEqualTo(migrationUser());
        assertThat(owner.queryForObject("SELECT count(*) FROM flyway_schema_history", Integer.class))
                .isEqualTo(14);
    }

    @Test
    void appPuedeHacerCrudYLockEInsertarYLeerAuditoriaConIdentity() {
        flyway(appUser(), "classpath:db/migration").migrate();
        assertThat(app.queryForObject("SELECT current_user", String.class)).isEqualTo(appUser());
        UUID id = UUID.randomUUID();
        app.update(
                "INSERT INTO users (id, email, password_hash, username, username_normalized) VALUES (?, ?, 'hash', ?, ?)",
                id,
                id + "@test.invalid",
                "@probe",
                "@probe");
        assertThat(app.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE", UUID.class, id))
                .isEqualTo(id);
        assertThat(app.update("UPDATE users SET bio = 'actualizado' WHERE id = ?", id))
                .isEqualTo(1);
        assertThat(app.update("DELETE FROM users WHERE id = ?", id)).isEqualTo(1);
        Long auditId = app.queryForObject(
                "INSERT INTO admin_audit_logs (actor_id, actor_email, action) "
                        + "VALUES (?, 'probe@test.invalid', 'EXPORTACION_USUARIOS') RETURNING id",
                Long.class,
                id);
        assertThat(auditId).isPositive();
        assertThat(app.queryForObject("SELECT actor_id FROM admin_audit_logs WHERE id = ?", UUID.class, auditId))
                .isEqualTo(id);
        assertPermissions();
    }

    @Test
    void appRechazaDdlRolesYMutacionesProtegidasPorPrivilegios() {
        flyway(appUser(), "classpath:db/migration").migrate();
        app.update(
                "INSERT INTO admin_audit_logs (actor_id, actor_email, action) VALUES (?, 'a@test.invalid', 'EXPORTACION_USUARIOS')",
                UUID.randomUUID());
        for (String sql : new String[] {
            "CREATE TABLE forbidden (id INT)",
            "CREATE TEMP TABLE forbidden (id INT)",
            "ALTER TABLE users ADD COLUMN forbidden INT",
            "DROP TABLE users",
            "TRUNCATE users CASCADE",
            "ALTER TABLE admin_audit_logs DISABLE TRIGGER ALL",
            "CREATE ROLE forbidden",
            "UPDATE admin_audit_logs SET detail = 'alterado'",
            "DELETE FROM admin_audit_logs",
            "TRUNCATE admin_audit_logs",
            "INSERT INTO flyway_schema_history (installed_rank) VALUES (100)",
            "UPDATE flyway_schema_history SET description = 'alterado'",
            "DELETE FROM flyway_schema_history"
        }) {
            assertThatThrownBy(() -> app.execute(sql))
                    .as(sql)
                    .rootCause()
                    .isInstanceOfSatisfying(
                            SQLException.class,
                            ex -> assertThat(ex.getSQLState()).isEqualTo("42501"));
        }
        for (String sql : new String[] {
            "UPDATE admin_audit_logs SET detail = 'alterado'",
            "DELETE FROM admin_audit_logs",
            "TRUNCATE admin_audit_logs"
        }) {
            assertThatThrownBy(() -> owner.execute(sql)).hasMessageContaining("Los logs de auditoría son inmutables");
        }
    }

    @Test
    void objetosDeUnaMigracionNuevaRecibenPermisosSinDarPropiedad() {
        Flyway flyway = flyway(appUser(), "classpath:db/migration", "classpath:db/permissions-test");
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(15);
        app.update("INSERT INTO permission_probe VALUES (nextval('permission_probe_seq'), 'nuevo')");
        assertThat(app.queryForObject("SELECT value FROM permission_probe FOR UPDATE", String.class))
                .isEqualTo("nuevo");
        assertThat(app.update("UPDATE permission_probe SET value = 'cambio'")).isEqualTo(1);
        assertThat(app.update("DELETE FROM permission_probe")).isEqualTo(1);
        assertThatThrownBy(() -> app.execute("TRUNCATE permission_probe"))
                .rootCause()
                .isInstanceOfSatisfying(
                        SQLException.class, ex -> assertThat(ex.getSQLState()).isEqualTo("42501"));
        assertPermissions();
    }

    @Test
    void callbackFallaSiFaltaElRolConInstruccionClara() {
        assertThatThrownBy(() -> flyway("identity_missing_test_role", "classpath:db/migration")
                        .migrate())
                .hasStackTraceContaining("El rol de aplicación identity_missing_test_role no existe")
                .hasStackTraceContaining("administrador");
    }

    @Test
    void callbackFallaSiElRolCoincideConElMigradorSinRevocarlePermisos() {
        assertThatThrownBy(
                        () -> flyway(migrationUser(), "classpath:db/migration").migrate())
                .hasStackTraceContaining("El rol de aplicación debe ser distinto del migrador");
        owner.execute("CREATE TABLE owner_still_works (id INT)");
        assertThat(owner.queryForObject("SELECT count(*) FROM flyway_schema_history", Integer.class))
                .isEqualTo(14);
    }

    @Test
    void rollbackPre253ValidaElHistorialConSoloElUsuarioApp() {
        flyway(appUser(), "classpath:db/migration").migrate();
        // La versión anterior no contiene el callback de #253.
        Flyway previous = Flyway.configure()
                .dataSource(url(), appUser(), appPassword())
                .locations("classpath:db/migration")
                .skipDefaultCallbacks(true)
                .load();
        assertThat(previous.migrate().migrationsExecuted).isZero();
    }

    @Test
    void modoMigracionCreaBaseVaciaConParidadYLaAppValidaConSuPropioUsuario() {
        owner.execute("DROP SCHEMA public CASCADE");
        try (ConfigurableApplicationContext migration = MigrationApplication.run(
                "--spring.config.import=",
                "--spring.flyway.url=" + url(),
                "--spring.flyway.user=" + migrationUser(),
                "--spring.flyway.password=" + migrationPassword(),
                "--app.admin.bootstrap.email=invalid",
                "--app.media.storage=s3")) {
            Flyway flyway = migration.getBean(Flyway.class);
            // Flyway agrega además un registro SCHEMA sin versión cuando crea public.
            assertThat(flyway.info().applied())
                    .filteredOn(info -> info.getVersion() != null)
                    .hasSize(14);
            assertThat(flyway.getConfiguration().getPlaceholders()).containsEntry("application_role", appUser());
            assertThat(migration.getClass().getName()).doesNotContain("WebServer");
            assertThat(migration.getBeanDefinitionNames())
                    .noneMatch(name -> name.equals("entityManagerFactory")
                            || name.equals("taskScheduler")
                            || name.equals("mailSender")
                            || name.equals("s3Client")
                            || name.equals("identityServiceApplication")
                            || name.equals("superAdminBootstrap")
                            || name.endsWith("Service")
                            || name.endsWith("Repository")
                            || name.endsWith("Controller"));
            assertPermissions();
        }
        try (ConfigurableApplicationContext application = new SpringApplicationBuilder(IdentityServiceApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.config.import=",
                        "--spring.datasource.url=" + url(),
                        "--spring.datasource.username=" + appUser(),
                        "--spring.datasource.password=" + appPassword(),
                        "--spring.flyway.user=" + migrationUser(),
                        "--spring.flyway.password=" + migrationPassword(),
                        "--app.deletion.reconcile-enabled=false",
                        "--app.privacy.reconcile-enabled=false")) {
            JdbcTemplate jdbc = application.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo(appUser());
            assertThat(application.getBean(Flyway.class).info().pending()).isEmpty();
            assertPermissions();
        }
    }

    @Test
    void modoMigracionRespetaUbicacionesYPlaceholdersConfigurados() {
        // La configuración explícita conserva callbacks y ubicaciones adicionales.
        try (ConfigurableApplicationContext migration = MigrationApplication.run(
                "--spring.config.import=",
                "--spring.flyway.url=" + url(),
                "--spring.flyway.user=" + migrationUser(),
                "--spring.flyway.password=" + migrationPassword(),
                "--spring.flyway.locations=classpath:db/migration,classpath:db/permissions-test",
                "--spring.flyway.placeholders.application_role=" + appUser())) {
            assertThat(migration.getBean(Flyway.class).info().applied()).hasSize(15);
            assertPermissions();
        }
    }

    @Test
    void modoMigracionUsaElPlaceholderConfigurado() {
        assertThatThrownBy(() -> MigrationApplication.run(
                        "--spring.config.import=",
                        "--spring.flyway.url=" + url(),
                        "--spring.flyway.user=" + migrationUser(),
                        "--spring.flyway.password=" + migrationPassword(),
                        "--spring.flyway.placeholders.application_role=identity_missing_test_role"))
                .hasStackTraceContaining("El rol de aplicación identity_missing_test_role no existe");
    }

    @Test
    void modoMigracionSaleConErrorYLogAnteCredencialIncorrecta(@TempDir Path directory) throws Exception {
        Path output = directory.resolve("migration.log");
        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                MigrationApplication.class.getName(),
                "--spring.config.import=");
        builder.environment().put("SPRING_FLYWAY_URL", url());
        builder.environment().put("SPRING_FLYWAY_USER", migrationUser());
        builder.environment().put("SPRING_FLYWAY_PASSWORD", "incorrect-test-password");
        builder.environment().remove("DB_USERNAME");
        builder.environment().remove("DB_PASSWORD");
        Process process = builder.redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        try {
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isNotZero();
            assertThat(Files.readString(output))
                    .contains("28P01", "PSQLException")
                    .doesNotContain(
                            "incorrect-test-password",
                            "password authentication failed",
                            "Starting MigrationApplication");
        } finally {
            process.destroyForcibly();
        }
    }

    private void assertPermissions() {
        assertThat(owner.queryForList("""
                SELECT tablename FROM pg_tables WHERE schemaname = 'public'
                AND tableowner <> current_user
                """, String.class)).isEmpty();
        assertThat(app.queryForObject("SELECT has_schema_privilege(current_user, 'public', 'USAGE')", Boolean.class))
                .isTrue();
        assertThat(app.queryForObject("SELECT has_schema_privilege(current_user, 'public', 'CREATE')", Boolean.class))
                .isFalse();
        assertThat(app.queryForObject("SELECT has_database_privilege(current_database(), 'TEMP')", Boolean.class))
                .isFalse();
        for (Map<String, Object> table :
                owner.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'")) {
            String name = table.get("tablename").toString();
            for (String privilege : new String[] {
                "SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE", "REFERENCES", "TRIGGER", "MAINTAIN"
            }) {
                boolean expected = privilege.equals("SELECT")
                        || (!name.equals("flyway_schema_history") && privilege.equals("INSERT"))
                        || (!name.equals("flyway_schema_history")
                                && !name.equals("admin_audit_logs")
                                && (privilege.equals("UPDATE") || privilege.equals("DELETE")));
                assertThat(app.queryForObject(
                                "SELECT has_table_privilege(current_user, ?, ?)",
                                Boolean.class,
                                "public." + name,
                                privilege))
                        .as("%s %s", name, privilege)
                        .isEqualTo(expected);
            }
        }
        for (String sequence :
                owner.queryForList("SELECT sequencename FROM pg_sequences WHERE schemaname = 'public'", String.class)) {
            for (String privilege : new String[] {"USAGE", "SELECT", "UPDATE"}) {
                assertThat(app.queryForObject(
                                "SELECT has_sequence_privilege(current_user, ?, ?)",
                                Boolean.class,
                                "public." + sequence,
                                privilege))
                        .as("%s %s", sequence, privilege)
                        .isEqualTo(!privilege.equals("UPDATE"));
            }
        }
        assertThat(app.queryForMap(
                                "SELECT rolsuper, rolcreatedb, rolcreaterole FROM pg_roles WHERE rolname = current_user")
                        .values())
                .containsOnly(false);
    }
}
