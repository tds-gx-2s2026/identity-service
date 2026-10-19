package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountStatusConflictException;
import com.udesax.identity_service.exception.AdminAccountConflictException;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.exception.AdminTargetNotFoundException;
import com.udesax.identity_service.exception.InvalidAdminExportFilterException;
import com.udesax.identity_service.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminActionsAuditTest {

    @Mock
    UserRepository userRepository;

    @Mock
    UserService userService;

    @Mock
    AdminAuditService auditService;

    @Mock
    UserCsvExporter userCsvExporter;

    @InjectMocks
    AdminUserService service;

    @Mock
    PasswordEncoder passwordEncoder;

    @Mock
    TemporaryPasswordGenerator temporaryPasswordGenerator;

    @Mock
    AdminEmailDomainPolicy emailDomainPolicy;

    @InjectMocks
    AdminAccountService accountService;

    @Test
    void suspenderAuditaConElActorLeidoYElMotivoEscapado() {
        User actor = actor();
        User target = target(AccountStatus.ACTIVE);

        service.suspend(actor.getId(), target.getId(), "  <b>Spam</b>  ");

        verify(auditService).record(actor, AdminAuditAction.BLOQUEO_USUARIO, target.getId(), "&lt;b&gt;Spam&lt;/b&gt;");
    }

    @Test
    void suspenderPropagaLaFallaDelLog() {
        User actor = actor();
        User target = target(AccountStatus.ACTIVE);
        var failure = new DataAccessResourceFailureException("sin conexión");
        doThrow(failure).when(auditService).record(any(), any(), any(), any());

        assertThatThrownBy(() -> service.suspend(actor.getId(), target.getId(), "Spam"))
                .isSameAs(failure);
    }

    @Test
    void suspenderSinPermisoNoRegistra() {
        User actor = actor();
        actor.setRole(Role.USER);

        assertThatThrownBy(() -> service.suspend(actor.getId(), UUID.randomUUID(), "Spam"))
                .isInstanceOf(AdminActionForbiddenException.class);
        verifyNoInteractions(auditService);
    }

    @Test
    void reactivarAuditaSinDetalle() {
        User actor = actor();
        User target = target(AccountStatus.SUSPENDED);

        service.reactivate(actor.getId(), target.getId());

        verify(auditService).record(actor, AdminAuditAction.DESBLOQUEO_USUARIO, target.getId(), null);
    }

    @Test
    void reactivarPropagaLaFallaDelLog() {
        User actor = actor();
        User target = target(AccountStatus.SUSPENDED);
        var failure = new DataAccessResourceFailureException("sin conexión");
        doThrow(failure).when(auditService).record(any(), any(), any(), any());

        assertThatThrownBy(() -> service.reactivate(actor.getId(), target.getId()))
                .isSameAs(failure);
    }

    @Test
    void exportarGeneraElCsvAntesDeAuditarSinCuentaAfectadaNiDetalle() {
        User actor = actor();
        List<User> users = List.of(new User());
        when(userRepository.findForAdminExport(any(), any())).thenReturn(users);

        service.export(actor.getId(), null, null);

        var order = inOrder(userCsvExporter, auditService);
        order.verify(userCsvExporter).export(users);
        order.verify(auditService).record(actor, AdminAuditAction.EXPORTACION_USUARIOS, null, null);
    }

    @Test
    void exportarNoRegistraSiFallaLaGeneracionDelCsv() {
        User actor = actor();
        var failure = new IllegalStateException("No se pudo generar el CSV");
        when(userCsvExporter.export(any())).thenThrow(failure);

        assertThatThrownBy(() -> service.export(actor.getId(), null, null)).isSameAs(failure);

        verifyNoInteractions(auditService);
    }

    @Test
    void exportarPropagaLaFallaDelLog() {
        User actor = actor();
        var failure = new DataAccessResourceFailureException("sin conexión");
        doThrow(failure).when(auditService).record(any(), any(), any(), any());

        assertThatThrownBy(() -> service.export(actor.getId(), null, null)).isSameAs(failure);
    }

    @ParameterizedTest
    @EnumSource(
            value = Role.class,
            names = {"MODERATOR", "SUPERADMIN"})
    void crearAdminAuditaLaCuentaYElRolSinGuardarLaTemporal(Role role) {
        User actor = actor();
        temporaryPassword();

        TemporaryCredential created =
                accountService.create(actor.getId(), "nueva@udesa.edu.ar", "@nueva", "Nueva", role);

        verify(auditService)
                .record(
                        actor,
                        AdminAuditAction.ALTA_ADMINISTRADOR,
                        created.admin().getId(),
                        role.name());
    }

    @Test
    void crearAdminPropagaLaFallaDelLog() {
        User actor = actor();
        temporaryPassword();
        var failure = new DataAccessResourceFailureException("sin conexión");
        doThrow(failure).when(auditService).record(any(), any(), any(), any());

        assertThatThrownBy(() ->
                        accountService.create(actor.getId(), "nueva@udesa.edu.ar", "@nueva", "Nueva", Role.MODERATOR))
                .isSameAs(failure);
    }

    @Test
    void regenerarAuditaLaCuentaSinLaTemporal() {
        User actor = actor();
        User target = target(AccountStatus.ACTIVE);
        target.setRole(Role.MODERATOR);
        target.setMustChangePassword(true);
        temporaryPassword();

        accountService.regenerate(actor.getId(), target.getId());

        verify(auditService).record(actor, AdminAuditAction.NUEVA_CONTRASENA_TEMPORAL, target.getId(), null);
    }

    @Test
    void regenerarPropagaLaFallaDelLog() {
        User actor = actor();
        User target = target(AccountStatus.ACTIVE);
        target.setRole(Role.MODERATOR);
        target.setMustChangePassword(true);
        temporaryPassword();
        var failure = new DataAccessResourceFailureException("sin conexión");
        doThrow(failure).when(auditService).record(any(), any(), any(), any());

        assertThatThrownBy(() -> accountService.regenerate(actor.getId(), target.getId()))
                .isSameAs(failure);
    }

    @ParameterizedTest
    @EnumSource(AdminAuditAction.class)
    void accionSinPermisoNoDejaLog(AdminAuditAction action) {
        User actor = actor();
        actor.setRole(Role.USER);
        UUID targetId = UUID.randomUUID();

        assertThatThrownBy(() -> execute(action, actor, targetId)).isInstanceOf(AdminActionForbiddenException.class);
        verifyNoInteractions(auditService);
    }

    @ParameterizedTest
    @EnumSource(AdminAuditAction.class)
    void validacionConflictoODestinoInexistenteNoDejanLog(AdminAuditAction action) {
        User actor = actor();
        switch (action) {
            case BLOQUEO_USUARIO -> {
                User target = target(AccountStatus.SUSPENDED);
                assertThatThrownBy(() -> service.suspend(actor.getId(), target.getId(), "Spam"))
                        .isInstanceOf(AccountStatusConflictException.class);
            }
            case DESBLOQUEO_USUARIO -> {
                User target = target(AccountStatus.ACTIVE);
                assertThatThrownBy(() -> service.reactivate(actor.getId(), target.getId()))
                        .isInstanceOf(AccountStatusConflictException.class);
            }
            case ALTA_ADMINISTRADOR -> {
                when(userRepository.existsByEmail("nueva@udesa.edu.ar")).thenReturn(true);
                assertThatThrownBy(() -> accountService.create(
                                actor.getId(), "nueva@udesa.edu.ar", "@nueva", "Nueva", Role.MODERATOR))
                        .isInstanceOf(AdminAccountConflictException.class);
            }
            case NUEVA_CONTRASENA_TEMPORAL -> {
                assertThatThrownBy(() -> accountService.regenerate(actor.getId(), UUID.randomUUID()))
                        .isInstanceOf(AdminTargetNotFoundException.class);
            }
            case EXPORTACION_USUARIOS -> {
                assertThatThrownBy(() -> service.export(actor.getId(), null, "DELETED"))
                        .isInstanceOf(InvalidAdminExportFilterException.class);
            }
        }
        verifyNoInteractions(auditService);
    }

    private void execute(AdminAuditAction action, User actor, UUID targetId) {
        switch (action) {
            case BLOQUEO_USUARIO -> service.suspend(actor.getId(), targetId, "Spam");
            case DESBLOQUEO_USUARIO -> service.reactivate(actor.getId(), targetId);
            case ALTA_ADMINISTRADOR ->
                accountService.create(actor.getId(), "nueva@udesa.edu.ar", "@nueva", "Nueva", Role.MODERATOR);
            case NUEVA_CONTRASENA_TEMPORAL -> accountService.regenerate(actor.getId(), targetId);
            case EXPORTACION_USUARIOS -> service.export(actor.getId(), null, null);
        }
    }

    private void temporaryPassword() {
        when(temporaryPasswordGenerator.generate()).thenReturn("Temporal1234abcd");
        when(passwordEncoder.encode("Temporal1234abcd")).thenReturn("hash");
        when(userRepository.save(any(User.class))).thenAnswer(call -> {
            User saved = call.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(UUID.randomUUID());
            }
            return saved;
        });
    }

    private User actor() {
        User actor = new User();
        actor.setId(UUID.randomUUID());
        actor.setEmail("email.actual@udesa.edu.ar");
        actor.setRole(Role.SUPERADMIN);
        actor.setStatus(AccountStatus.ACTIVE);
        when(userRepository.findById(actor.getId())).thenReturn(Optional.of(actor));
        return actor;
    }

    private User target(AccountStatus status) {
        User target = new User();
        target.setId(UUID.randomUUID());
        target.setRole(Role.USER);
        target.setStatus(status);
        when(userRepository.findByIdForUpdate(target.getId())).thenReturn(Optional.of(target));
        return target;
    }
}
