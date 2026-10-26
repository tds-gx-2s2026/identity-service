package com.udesax.identity_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.udesax.identity_service.dto.AdminAuditItem;
import com.udesax.identity_service.dto.AdminAuditPage;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.AdminAuditLog;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.AdminAuditRepository;
import com.udesax.identity_service.repository.AuthSessionRepository;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.RefreshTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AdminAuditService;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.SecurityNotificationSender;
import com.udesax.identity_service.service.UserCsvExporter;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AdminAuditIntegrationTest {

    private static final String PASSWORD = "Password123";

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> "integration-secret-that-is-definitely-at-least-32-bytes-000000");
    }

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Flyway flyway;

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuthSessionRepository authSessionRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    EmailVerificationTokenRepository emailVerificationTokenRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    AdminAuditService auditService;

    @Autowired
    PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    AdminAuditRepository auditRepository;

    @MockitoSpyBean
    UserCsvExporter userCsvExporter;

    @MockitoBean
    SecurityNotificationSender notificationSender;

    @MockitoBean
    ImageStorage imageStorage;

    private User superadmin;
    private User moderator;
    private User student;

    @BeforeEach
    void setUp() {
        clearUsers();
        superadmin = newUser("root@udesa.edu.ar", "@root", Role.SUPERADMIN);
        moderator = newUser("mod@udesa.edu.ar", "@moderador", Role.MODERATOR);
        student = newUser("ana@udesa.edu.ar", "@ana", Role.USER);
    }

    @AfterEach
    void tearDown() {
        clearUsers();
    }

    @Test
    void recordUsaLaHoraDePostgresYLaRecuperaEnLaEntidad() {
        Instant databaseNow = new TransactionTemplate(transactionManager).execute(status -> {
            Instant now = jdbc.queryForObject("SELECT now()", java.sql.Timestamp.class)
                    .toInstant();
            auditService.record(superadmin, AdminAuditAction.EXPORTACION_USUARIOS, null, null);
            return now;
        });

        ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(auditRepository).insert(captor.capture());
        assertThat(captor.getValue().getCreatedAt()).isEqualTo(databaseNow);
        assertThat(jdbc.queryForObject(
                                "SELECT created_at FROM admin_audit_logs WHERE actor_id = ?",
                                java.sql.Timestamp.class,
                                superadmin.getId())
                        .toInstant())
                .isEqualTo(databaseNow);
    }

    @Test
    void superadminConsultaConBarraFinalConLaMismaRespuesta() throws Exception {
        insert(superadmin.getId(), student.getId(), Instant.now());
        String token = login(superadmin);
        String body = perform(get("/admin/audit-logs").param("page", "0"), token)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        perform(get("/admin/audit-logs/").param("page", "0"), token)
                .andExpect(status().isOk())
                .andExpect(content().json(body))
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20));
    }

    @Test
    void moderadorNoPuedeConsultarConBarraFinal() throws Exception {
        perform(get("/admin/audit-logs/").param("page", "0"), login(moderator)).andExpect(status().isForbidden());
    }

    @Test
    void createdAtSeSerializaEnIso8601UtcConZ() throws Exception {
        insert(superadmin.getId(), student.getId(), Instant.now());

        perform(get("/admin/audit-logs").param("page", "0"), login(superadmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].createdAt")
                        .value(matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z$")));
    }

    @Test
    void postgresRechazaUpdateDeleteYTruncateSinPerderElRegistro() {
        UUID actorId = UUID.randomUUID();
        Long id = jdbc.queryForObject("""
                INSERT INTO admin_audit_logs (created_at, actor_id, actor_email, action)
                VALUES (CURRENT_TIMESTAMP, ?, 'admin@udesa.edu.ar', 'EXPORTACION_USUARIOS') RETURNING id
                """, Long.class, actorId);

        assertThatThrownBy(() -> jdbc.update("UPDATE admin_audit_logs SET detail = 'alterado' WHERE id = ?", id))
                .rootCause()
                .hasMessageContaining("permission denied for table admin_audit_logs");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM admin_audit_logs WHERE id = ?", id))
                .rootCause()
                .hasMessageContaining("permission denied for table admin_audit_logs");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE admin_audit_logs"))
                .rootCause()
                .hasMessageContaining("permission denied for table admin_audit_logs");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_audit_logs WHERE actor_id = ?", Long.class, actorId))
                .isEqualTo(1);
    }

    @Test
    void lasCincoAccionesPersistenSuFilaYAparecenEnElListado() throws Exception {
        String token = login(superadmin);
        superadmin.setEmail("email.actual@udesa.edu.ar");
        userRepository.saveAndFlush(superadmin);
        Instant before = Instant.now().minusSeconds(1);

        perform(post("/admin/users/{id}/suspend", student.getId()).content("{\"reason\":\"  <b>Spam</b>  \"}"), token)
                .andExpect(status().isOk());
        perform(post("/admin/users/{id}/reactivate", student.getId()), token).andExpect(status().isOk());
        String created = perform(createAdmin(), token)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID adminId = UUID.fromString(JsonPath.read(created, "$.admin.id"));
        String temporary = JsonPath.read(created, "$.temporaryPassword");
        String regenerated = perform(post("/admin/admins/{id}/temporary-password", adminId), token)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String newTemporary = JsonPath.read(regenerated, "$.temporaryPassword");
        perform(get("/admin/users/export"), token).andExpect(status().isOk());

        List<AdminAuditItem> entries = ownEntries(token, superadmin.getId());
        assertThat(entries).hasSize(5);
        assertThat(count(superadmin.getId())).isEqualTo(5);
        assertThat(entries)
                .extracting(AdminAuditItem::action)
                .containsExactlyInAnyOrder(
                        AdminAuditAction.EXPORTACION_USUARIOS,
                        AdminAuditAction.NUEVA_CONTRASENA_TEMPORAL,
                        AdminAuditAction.ALTA_ADMINISTRADOR,
                        AdminAuditAction.DESBLOQUEO_USUARIO,
                        AdminAuditAction.BLOQUEO_USUARIO);
        // Se exige el orden por fecha del contrato y no el de ejecución: el reloj del
        // servidor puede retroceder unos milisegundos entre una acción y la siguiente.
        assertThat(entries)
                .isSortedAccordingTo(Comparator.comparing(AdminAuditItem::createdAt)
                        .thenComparing(AdminAuditItem::id)
                        .reversed());
        assertThat(entries).allSatisfy(entry -> {
            assertThat(entry.id()).isPositive();
            assertThat(entry.actorId()).isEqualTo(superadmin.getId());
            assertThat(entry.actorEmail()).isEqualTo("email.actual@udesa.edu.ar");
            assertThat(entry.createdAt()).isBetween(before, Instant.now().plusSeconds(1));
        });
        assertTarget(entryFor(entries, AdminAuditAction.EXPORTACION_USUARIOS), null, null, null);
        assertTarget(entryFor(entries, AdminAuditAction.NUEVA_CONTRASENA_TEMPORAL), adminId, "@nuevo_mod", null);
        assertTarget(entryFor(entries, AdminAuditAction.ALTA_ADMINISTRADOR), adminId, "@nuevo_mod", "MODERATOR");
        assertTarget(entryFor(entries, AdminAuditAction.DESBLOQUEO_USUARIO), student.getId(), "@ana", null);
        assertTarget(
                entryFor(entries, AdminAuditAction.BLOQUEO_USUARIO),
                student.getId(),
                "@ana",
                "&lt;b&gt;Spam&lt;/b&gt;");
        assertThat(mapper.writeValueAsString(entries))
                .doesNotContain(temporary, newTemporary, PASSWORD, "passwordHash");
    }

    @Test
    void moderadorBloqueaYDesbloqueaConSuIdentidadEnAmbosRegistros() throws Exception {
        String token = login(moderator);

        perform(
                        post("/admin/users/{id}/suspend", student.getId())
                                .content("{\"reason\":\"  Publicación <b>spam</b>  \"}"),
                        token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suspensionReason").value("Publicación &lt;b&gt;spam&lt;/b&gt;"));
        perform(post("/admin/users/{id}/reactivate", student.getId()), token).andExpect(status().isOk());

        List<AdminAuditItem> entries = ownEntries(login(superadmin), moderator.getId());
        assertThat(count(moderator.getId())).isEqualTo(2);
        assertThat(entries)
                .extracting(AdminAuditItem::action, AdminAuditItem::detail)
                .containsExactlyInAnyOrder(
                        tuple(AdminAuditAction.DESBLOQUEO_USUARIO, null),
                        tuple(AdminAuditAction.BLOQUEO_USUARIO, "Publicación &lt;b&gt;spam&lt;/b&gt;"));
        assertThat(userRepository.findById(student.getId()).orElseThrow().getSuspensionReason())
                .isEqualTo("Publicación &lt;b&gt;spam&lt;/b&gt;");
        assertThat(entries).allSatisfy(entry -> {
            assertThat(entry.actorId()).isEqualTo(moderator.getId());
            assertThat(entry.actorEmail()).isEqualTo(moderator.getEmail());
            assertThat(entry.targetUserId()).isEqualTo(student.getId());
        });
    }

    @Test
    void siFallaLaGeneracionDelCsvRespondeErrorYNoQuedaLog() throws Exception {
        String token = login(superadmin);
        doThrow(new IllegalStateException("No se pudo generar el CSV"))
                .when(userCsvExporter)
                .export(any());

        perform(get("/admin/users/export"), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("No se pudo generar el CSV"));

        assertThat(count(superadmin.getId())).isZero();
    }

    @Test
    void siLaAccionFallaAlConfirmarNoQuedaRegistroHuerfano() throws Exception {
        String token = login(superadmin);
        JdbcTemplate migrationJdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        try {
            migrationJdbc.execute("""
                    CREATE FUNCTION reject_audit_action_commit() RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'No se pudo confirmar la acción' USING ERRCODE = '23514';
                    END; $$
                    """);
            migrationJdbc.execute("""
                    CREATE CONSTRAINT TRIGGER reject_audit_action_commit AFTER UPDATE ON users
                    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
                    WHEN (NEW.id = '%s'::uuid) EXECUTE FUNCTION reject_audit_action_commit()
                    """.formatted(student.getId()));

            perform(post("/admin/users/{id}/suspend", student.getId()).content("{\"reason\":\"Spam\"}"), token)
                    .andExpect(status().isServiceUnavailable());

            assertThat(userRepository.findById(student.getId()).orElseThrow().getStatus())
                    .isEqualTo(AccountStatus.ACTIVE);
            assertThat(jdbc.queryForObject(
                            "SELECT count(*) FROM admin_audit_logs WHERE target_user_id = ?",
                            Long.class,
                            student.getId()))
                    .isZero();
        } finally {
            migrationJdbc.execute("DROP TRIGGER IF EXISTS reject_audit_action_commit ON users");
            migrationJdbc.execute("DROP FUNCTION IF EXISTS reject_audit_action_commit()");
        }
    }

    @ParameterizedTest
    @EnumSource(AdminAuditAction.class)
    void fallaDelLogRevierteLaAccionYLaInsercionYResponde503(AdminAuditAction action) throws Exception {
        String token = login(superadmin);
        String studentToken = login(student);
        if (action == AdminAuditAction.DESBLOQUEO_USUARIO) {
            student.setStatus(AccountStatus.SUSPENDED);
            userRepository.saveAndFlush(student);
        }
        moderator.setMustChangePassword(true);
        moderator.setTemporaryPasswordExpiresAt(Instant.now().plus(Duration.ofHours(1)));
        userRepository.saveAndFlush(moderator);
        String previousHash = moderator.getPasswordHash();
        Instant previousExpiry =
                userRepository.findById(moderator.getId()).orElseThrow().getTemporaryPasswordExpiresAt();
        doAnswer(call -> {
                    call.callRealMethod();
                    throw new DataAccessResourceFailureException("falló la auditoría");
                })
                .when(auditRepository)
                .insert(any());

        String body = perform(actionRequest(action), token)
                .andExpect(status().isServiceUnavailable())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).contains("Servicio de identidad no disponible").doesNotContain("falló la auditoría", "\"ID\"");
        assertThat(count(superadmin.getId())).isZero();
        User persisted = userRepository.findById(student.getId()).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(student.getStatus());
        assertThat(persisted.getSuspensionReason()).isNull();
        User pending = userRepository.findById(moderator.getId()).orElseThrow();
        assertThat(pending.getPasswordHash()).isEqualTo(previousHash);
        assertThat(pending.getTemporaryPasswordExpiresAt()).isEqualTo(previousExpiry);
        assertThat(userRepository.findByEmail("nuevo@udesa.edu.ar")).isEmpty();
        if (action == AdminAuditAction.BLOQUEO_USUARIO) {
            perform(get("/users/me"), studentToken).andExpect(status().isOk());
            assertThat(refreshTokenRepository.findAll().stream()
                            .filter(t -> t.getUserId().equals(student.getId())))
                    .allSatisfy(t -> assertThat(t.isRevoked()).isFalse());
        }
    }

    @Test
    void accionesRechazadasYLecturasNoDejanLog() throws Exception {
        String token = login(superadmin);
        String modToken = login(moderator);
        perform(post("/admin/users/{id}/suspend", student.getId()).content("{\"reason\":\" \"}"), token)
                .andExpect(status().isBadRequest());
        perform(post("/admin/users/{id}/suspend", UUID.randomUUID()).content("{\"reason\":\"Spam\"}"), token)
                .andExpect(status().isNotFound());
        perform(post("/admin/users/{id}/reactivate", student.getId()), token).andExpect(status().isConflict());
        perform(get("/admin/users/export"), modToken).andExpect(status().isForbidden());
        perform(get("/admin/users/export").param("status", "DELETED"), token).andExpect(status().isBadRequest());
        perform(post("/admin/admins/{id}/temporary-password", moderator.getId()), token)
                .andExpect(status().isConflict());
        perform(post("/admin/admins").content("""
                {"email":"ana@udesa.edu.ar","username":"@otra","displayName":"Otra","role":"MODERATOR"}
                """), token).andExpect(status().isConflict());
        perform(get("/admin/users/lookup").param("q", "@ana"), token).andExpect(status().isOk());
        perform(get("/admin/admins"), token).andExpect(status().isOk());
        auditPage(token, 0);

        assertThat(count(superadmin.getId())).isZero();
        assertThat(count(moderator.getId())).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void noHayRutasDeEscrituraNiModificanRegistros(String method) throws Exception {
        long id = insert(superadmin.getId(), student.getId(), Instant.now());
        String token = login(superadmin);

        for (String path : List.of("/admin/audit-logs", "/admin/audit-logs/" + id)) {
            perform(request(HttpMethod.valueOf(method), path).content("{}"), token)
                    .andExpect(status().is4xxClientError());
        }

        assertThat(count(superadmin.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT action FROM admin_audit_logs WHERE id = ?", String.class, id))
                .isEqualTo("BLOQUEO_USUARIO");
    }

    @Test
    void paginaDe20ConOrdenDescendenteDesempateYTotalesSinRepetir() throws Exception {
        String token = login(superadmin);
        AdminAuditPage before = auditPage(token, 0);
        List<Long> ids = new ArrayList<>();
        for (int index = 0; index < 45; index++) {
            ids.add(insert(
                    superadmin.getId(),
                    student.getId(),
                    Instant.parse(index < 20 ? "2026-10-17T18:00:00Z" : "2026-10-17T18:00:01Z")));
        }

        AdminAuditPage first = auditPage(token, 0);
        assertThat(first.size()).isEqualTo(20);
        assertThat(first.items()).hasSize(20);
        assertThat(first.totalElements() - before.totalElements()).isEqualTo(45);
        assertThat(first.totalPages()).isEqualTo((int) ((first.totalElements() + 19) / 20));
        List<AdminAuditItem> own = ownEntries(token, superadmin.getId());
        Collections.reverse(ids);
        assertThat(own)
                .extracting(AdminAuditItem::id)
                .containsExactlyElementsOf(ids)
                .doesNotHaveDuplicates();
        assertThat(own)
                .isSortedAccordingTo(Comparator.comparing(AdminAuditItem::createdAt)
                        .thenComparing(AdminAuditItem::id)
                        .reversed());

        AdminAuditPage beyondLast = auditPage(token, 99999);
        assertThat(beyondLast.items()).isEmpty();
        assertThat(beyondLast.totalElements()).isEqualTo(first.totalElements());
        assertThat(beyondLast.totalPages()).isEqualTo(first.totalPages());
    }

    @Test
    void fechaMasRecientePrecedeAUnIdMayorConFechaAnterior() throws Exception {
        String token = login(superadmin);
        Instant newer = jdbc.queryForObject(
                        "SELECT coalesce(max(created_at), CURRENT_TIMESTAMP) + INTERVAL '2 seconds' FROM admin_audit_logs",
                        java.sql.Timestamp.class)
                .toInstant();
        long newerId = insert(superadmin.getId(), student.getId(), newer);
        long olderId = insert(superadmin.getId(), student.getId(), newer.minusSeconds(1));
        assertThat(olderId).isGreaterThan(newerId);

        assertThat(auditPage(token, 0).items()).extracting(AdminAuditItem::id).startsWith(newerId, olderId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "100000", "abc", "1.5", "2147483648", "0x10", "1 2"})
    void paginaInvalidaResponde400(String page) throws Exception {
        perform(get("/admin/audit-logs").param("page", page), login(superadmin)).andExpect(status().isBadRequest());
        assertThat(count(superadmin.getId())).isZero();
    }

    @Test
    void soloSuperadminPuedeConsultarConSesion() throws Exception {
        mvc.perform(get("/admin/audit-logs")).andExpect(status().isUnauthorized());
        for (User actor : List.of(moderator, student)) {
            String token = login(actor);
            perform(get("/admin/audit-logs"), token).andExpect(status().isForbidden());
            perform(get("/admin/audit-logs/42"), token).andExpect(status().isForbidden());
        }
        String token = login(superadmin);
        superadmin.setRole(Role.MODERATOR);
        userRepository.saveAndFlush(superadmin);
        perform(get("/admin/audit-logs"), token).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @EnumSource(
            value = AccountStatus.class,
            names = {"SUSPENDED", "DELETED"})
    void actorInactivoPierdeLaSesionYRecibe401(AccountStatus status) throws Exception {
        String token = login(superadmin);
        superadmin.setStatus(status);
        userRepository.saveAndFlush(superadmin);

        // Como en el resto de las rutas: el filtro JWT ya no acepta la sesión de una cuenta inactiva.
        perform(get("/admin/audit-logs"), token).andExpect(status().isUnauthorized());
    }

    @Test
    void conservaEmailHistoricoYResuelveHandleActualSinExponerCuentasEliminadas() throws Exception {
        String token = login(superadmin);
        insert(superadmin.getId(), student.getId(), Instant.now());
        insert(superadmin.getId(), UUID.randomUUID(), Instant.now());
        insert(superadmin.getId(), null, Instant.now());
        superadmin.setEmail("otro@udesa.edu.ar");
        userRepository.saveAndFlush(superadmin);
        student.setUsername("@renombrada");
        student.setUsernameNormalized("@renombrada");
        userRepository.saveAndFlush(student);

        List<AdminAuditItem> entries = ownEntries(token, superadmin.getId());
        assertThat(entries).allSatisfy(entry -> assertThat(entry.actorEmail()).isEqualTo("root@udesa.edu.ar"));
        assertThat(entries)
                .filteredOn(entry -> student.getId().equals(entry.targetUserId()))
                .singleElement()
                .satisfies(entry -> assertThat(entry.targetUsername()).isEqualTo("@renombrada"));
        assertThat(entries)
                .filteredOn(entry -> !student.getId().equals(entry.targetUserId()))
                .allSatisfy(entry -> assertThat(entry.targetUsername()).isNull());

        student.setStatus(AccountStatus.DELETED);
        userRepository.saveAndFlush(student);
        assertThat(ownEntries(token, superadmin.getId()))
                .allSatisfy(entry -> assertThat(entry.targetUsername()).isNull());
        assertThat(count(superadmin.getId())).isEqualTo(3);
    }

    private static AdminAuditItem entryFor(List<AdminAuditItem> entries, AdminAuditAction action) {
        return entries.stream()
                .filter(entry -> entry.action() == action)
                .findFirst()
                .orElseThrow();
    }

    private void assertTarget(AdminAuditItem entry, UUID id, String username, String detail) {
        assertThat(entry.targetUserId()).isEqualTo(id);
        assertThat(entry.targetUsername()).isEqualTo(username);
        assertThat(entry.detail()).isEqualTo(detail);
    }

    private MockHttpServletRequestBuilder actionRequest(AdminAuditAction action) {
        return switch (action) {
            case BLOQUEO_USUARIO ->
                post("/admin/users/{id}/suspend", student.getId()).content("{\"reason\":\"Spam\"}");
            case DESBLOQUEO_USUARIO -> post("/admin/users/{id}/reactivate", student.getId());
            case ALTA_ADMINISTRADOR -> createAdmin();
            case NUEVA_CONTRASENA_TEMPORAL -> post("/admin/admins/{id}/temporary-password", moderator.getId());
            case EXPORTACION_USUARIOS -> get("/admin/users/export");
        };
    }

    private MockHttpServletRequestBuilder createAdmin() {
        return post("/admin/admins").content("""
                {"email":"nuevo@udesa.edu.ar","username":"@nuevo_mod","displayName":"Nuevo","role":"MODERATOR"}
                """);
    }

    private AdminAuditPage auditPage(String token, int page) throws Exception {
        String body = perform(get("/admin/audit-logs").param("page", Integer.toString(page)), token)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return mapper.readValue(body, AdminAuditPage.class);
    }

    private List<AdminAuditItem> ownEntries(String token, UUID actorId) throws Exception {
        AdminAuditPage first = auditPage(token, 0);
        List<AdminAuditItem> own = new ArrayList<>();
        for (int page = 0; page < first.totalPages(); page++) {
            AdminAuditPage current = page == 0 ? first : auditPage(token, page);
            assertThat(current.page()).isEqualTo(page);
            assertThat(current.size()).isEqualTo(20);
            assertThat(current.items()).hasSizeLessThanOrEqualTo(20);
            if (page + 1 < first.totalPages()) {
                assertThat(current.items()).hasSize(20);
            }
            current.items().stream()
                    .filter(entry -> entry.actorId().equals(actorId))
                    .forEach(own::add);
        }
        return own;
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(
                request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON));
    }

    private String login(User user) throws Exception {
        String path = user.getRole() == Role.USER ? "/auth/login" : "/auth/admin/login";
        String body = mvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private long insert(UUID actorId, UUID targetId, Instant createdAt) {
        return jdbc.queryForObject("""
                INSERT INTO admin_audit_logs (created_at, actor_id, actor_email, action, target_user_id)
                VALUES (?, ?, 'root@udesa.edu.ar', 'BLOQUEO_USUARIO', ?) RETURNING id
                """, Long.class, java.sql.Timestamp.from(createdAt), actorId, targetId);
    }

    private long count(UUID actorId) {
        return jdbc.queryForObject("SELECT count(*) FROM admin_audit_logs WHERE actor_id = ?", Long.class, actorId);
    }

    private User newUser(String email, String username, Role role) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setUsernameNormalized(username);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setStatus(AccountStatus.ACTIVE);
        user.setEmailVerified(true);
        return userRepository.saveAndFlush(user);
    }

    private void clearUsers() {
        refreshTokenRepository.deleteAll();
        authSessionRepository.deleteAll();
        emailVerificationTokenRepository.deleteAll();
        userRepository.deleteAll();
    }
}
