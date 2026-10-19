package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountStatusConflictException;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.exception.AdminTargetNotFoundException;
import com.udesax.identity_service.exception.InvalidAdminExportFilterException;
import com.udesax.identity_service.exception.InvalidAdminLookupException;
import com.udesax.identity_service.exception.InvalidAdminSearchException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    @Mock
    UserRepository userRepository;

    @Mock
    UserService userService;

    @Mock
    AdminAuditService adminAuditService;

    @Mock
    UserCsvExporter userCsvExporter;

    @Mock
    AdminUserCountsClient countsClient;

    AdminUserService service;

    @BeforeEach
    void setUp() {
        service = new AdminUserService(userRepository, userService, adminAuditService, userCsvExporter, countsClient);
    }

    // --- suspender ---

    @Test
    void moderadorSuspendeUsuarioGuardandoMotivoAutorYFechaYRevocandoSesiones() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.ACTIVE));

        service.suspend(moderator.getId(), target.getId(), "Spam reiterado");

        assertThat(target.getSuspensionReason()).isEqualTo("Spam reiterado");
        assertThat(target.getSuspendedBy()).isEqualTo(moderator.getId());
        assertThat(target.getSuspendedAt()).isNotNull();
        // changeAccountStatus es quien revoca sesiones y refresh tokens
        verify(userService).changeAccountStatus(target.getId(), AccountStatus.SUSPENDED);
    }

    @Test
    void motivoSeRecortaYSeEscapaComoElRestoDelTextoLibre() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.ACTIVE));

        service.suspend(moderator.getId(), target.getId(), "  Publicación <b>spam</b>  ");

        assertThat(target.getSuspensionReason()).isEqualTo("Publicación &lt;b&gt;spam&lt;/b&gt;");
        verify(adminAuditService)
                .record(
                        moderator,
                        AdminAuditAction.BLOQUEO_USUARIO,
                        target.getId(),
                        "Publicación &lt;b&gt;spam&lt;/b&gt;");
    }

    @Test
    void motivoEnBlancoNoSuspende() {
        UUID moderatorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        assertThatThrownBy(() -> service.suspend(moderatorId, targetId, "   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.suspend(moderatorId, targetId, null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    @Test
    void superadminPuedeSuspenderModerador() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        User target = lockable(user(Role.MODERATOR, AccountStatus.ACTIVE));

        service.suspend(superadmin.getId(), target.getId(), "Abuso del panel");

        verify(userService).changeAccountStatus(target.getId(), AccountStatus.SUSPENDED);
    }

    @Test
    void moderadorNoPuedeSuspenderOtroModerador() {
        assertForbiddenSuspension(Role.MODERATOR, Role.MODERATOR);
    }

    @Test
    void moderadorNoPuedeSuspenderSuperadmin() {
        assertForbiddenSuspension(Role.MODERATOR, Role.SUPERADMIN);
    }

    @Test
    void superadminNoPuedeSuspenderOtroSuperadmin() {
        // No decidido por el equipo: falla cerrado hasta que se defina.
        assertForbiddenSuspension(Role.SUPERADMIN, Role.SUPERADMIN);
    }

    @Test
    void nadiePuedeSuspenderSuPropiaCuenta() {
        User superadmin = user(Role.SUPERADMIN, AccountStatus.ACTIVE);
        when(userRepository.findById(superadmin.getId())).thenReturn(Optional.of(superadmin));

        assertThatThrownBy(() -> service.suspend(superadmin.getId(), superadmin.getId(), "motivo"))
                .isInstanceOf(AdminActionForbiddenException.class);
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    @Test
    void actorSinRolAdministrativoNoPuedeSuspender() {
        User regular = persisted(user(Role.USER, AccountStatus.ACTIVE));
        User target = user(Role.USER, AccountStatus.ACTIVE);

        assertThatThrownBy(() -> service.suspend(regular.getId(), target.getId(), "motivo"))
                .isInstanceOf(AdminActionForbiddenException.class);
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    @Test
    void actorNoActivoNoPuedeSuspender() {
        User suspendedAdmin = persisted(user(Role.SUPERADMIN, AccountStatus.SUSPENDED));
        User target = user(Role.USER, AccountStatus.ACTIVE);

        assertThatThrownBy(() -> service.suspend(suspendedAdmin.getId(), target.getId(), "motivo"))
                .isInstanceOf(AdminActionForbiddenException.class);
    }

    @Test
    void suspenderUsuarioInexistenteDevuelveNoEncontrado() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        UUID missing = UUID.randomUUID();
        when(userRepository.findByIdForUpdate(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.suspend(moderator.getId(), missing, "motivo"))
                .isInstanceOf(AdminTargetNotFoundException.class);
    }

    @Test
    void suspenderCuentaEliminadaDevuelveNoEncontrado() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.DELETED));

        assertThatThrownBy(() -> service.suspend(moderator.getId(), target.getId(), "motivo"))
                .isInstanceOf(AdminTargetNotFoundException.class);
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    @Test
    void suspenderCuentaYaSuspendidaEsConflictoYNoPisaElMotivoOriginal() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.SUSPENDED));
        target.setSuspensionReason("motivo original");

        assertThatThrownBy(() -> service.suspend(moderator.getId(), target.getId(), "otro motivo"))
                .isInstanceOf(AccountStatusConflictException.class);
        assertThat(target.getSuspensionReason()).isEqualTo("motivo original");
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    // --- reactivar ---

    @Test
    void reactivarVuelveAActiveYConservaLosDatosDeLaUltimaSuspension() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.SUSPENDED));
        UUID suspendedBy = UUID.randomUUID();
        Instant suspendedAt = Instant.parse("2026-09-27T12:00:00Z");
        target.setSuspensionReason("Spam");
        target.setSuspendedAt(suspendedAt);
        target.setSuspendedBy(suspendedBy);

        service.reactivate(moderator.getId(), target.getId());

        // La cuenta conserva la última suspensión aunque también exista el historial.
        assertThat(target.getSuspensionReason()).isEqualTo("Spam");
        assertThat(target.getSuspendedAt()).isEqualTo(suspendedAt);
        assertThat(target.getSuspendedBy()).isEqualTo(suspendedBy);
        verify(userService).changeAccountStatus(target.getId(), AccountStatus.ACTIVE);
    }

    @Test
    void suspenderDeNuevoUnaCuentaReactivadaReemplazaLosDatosDeLaSuspensionAnterior() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.ACTIVE));
        target.setSuspensionReason("motivo anterior");
        target.setSuspendedAt(Instant.parse("2026-09-01T12:00:00Z"));
        target.setSuspendedBy(UUID.randomUUID());

        service.suspend(moderator.getId(), target.getId(), "motivo nuevo");

        assertThat(target.getSuspensionReason()).isEqualTo("motivo nuevo");
        assertThat(target.getSuspendedBy()).isEqualTo(moderator.getId());
        assertThat(target.getSuspendedAt()).isAfter(Instant.parse("2026-09-01T12:00:00Z"));
    }

    @Test
    void reactivarCuentaActivaEsConflicto() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.reactivate(moderator.getId(), target.getId()))
                .isInstanceOf(AccountStatusConflictException.class);
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    @Test
    void reactivarCuentaEliminadaDevuelveNoEncontrado() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.USER, AccountStatus.DELETED));

        assertThatThrownBy(() -> service.reactivate(moderator.getId(), target.getId()))
                .isInstanceOf(AdminTargetNotFoundException.class);
    }

    @Test
    void moderadorNoPuedeReactivarOtroModerador() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = lockable(user(Role.MODERATOR, AccountStatus.SUSPENDED));

        assertThatThrownBy(() -> service.reactivate(moderator.getId(), target.getId()))
                .isInstanceOf(AdminActionForbiddenException.class);
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    @Test
    void superadminPuedeReactivarModerador() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        User target = lockable(user(Role.MODERATOR, AccountStatus.SUSPENDED));

        service.reactivate(superadmin.getId(), target.getId());

        verify(userService).changeAccountStatus(target.getId(), AccountStatus.ACTIVE);
    }

    // --- busqueda exacta ---

    @Test
    void buscaPorId() {
        User target = user(Role.USER, AccountStatus.ACTIVE);
        when(userRepository.findById(target.getId())).thenReturn(Optional.of(target));

        assertThat(service.lookup(target.getId().toString())).isSameAs(target);
    }

    @Test
    void buscaPorEmailSinDistinguirMayusculas() {
        User target = user(Role.USER, AccountStatus.ACTIVE);
        when(userRepository.findByEmail("ana@udesa.edu.ar")).thenReturn(Optional.of(target));

        assertThat(service.lookup("  Ana@UdeSA.edu.ar ")).isSameAs(target);
    }

    @Test
    void buscaPorHandleConOSinArroba() {
        User target = user(Role.USER, AccountStatus.ACTIVE);
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(target));

        assertThat(service.lookup("@Ana")).isSameAs(target);
        assertThat(service.lookup("ana")).isSameAs(target);
    }

    @Test
    void laBusquedaDevuelveCuentasSuspendidasParaPoderReactivarlas() {
        User target = user(Role.USER, AccountStatus.SUSPENDED);
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(target));

        assertThat(service.lookup("@ana")).isSameAs(target);
    }

    @Test
    void laBusquedaNoDevuelveCuentasEliminadas() {
        User target = user(Role.USER, AccountStatus.DELETED);
        when(userRepository.findByUsernameNormalized("@ana")).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> service.lookup("@ana")).isInstanceOf(AdminTargetNotFoundException.class);
    }

    @Test
    void laBusquedaSinCoincidenciaDevuelveNoEncontrado() {
        when(userRepository.findByUsernameNormalized("@nadie")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.lookup("@nadie")).isInstanceOf(AdminTargetNotFoundException.class);
    }

    @Test
    void laBusquedaVaciaEsInvalida() {
        assertThatThrownBy(() -> service.lookup("  ")).isInstanceOf(InvalidAdminLookupException.class);
        assertThatThrownBy(() -> service.lookup(null)).isInstanceOf(InvalidAdminLookupException.class);
    }

    // --- exportacion CSV (#169) ---

    @Test
    void superadminExportaTodasLasCuentasNoEliminadasSinFiltro() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        List<User> expected = List.of(user(Role.USER, AccountStatus.ACTIVE));
        when(userRepository.findForAdminExport(
                        List.of(AccountStatus.ACTIVE, AccountStatus.SUSPENDED, AccountStatus.UNDER_REVIEW), "%"))
                .thenReturn(expected);
        byte[] csv = new byte[] {1, 2, 3};
        when(userCsvExporter.export(expected)).thenReturn(csv);

        assertThat(service.export(superadmin.getId(), null, null)).isSameAs(csv);
        assertThat(service.export(superadmin.getId(), "   ", "  ")).isSameAs(csv);
    }

    @Test
    void elFiltroDeTextoEsParcialSinMayusculasYEscapaComodines() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        service.export(superadmin.getId(), "  An_A%\\  ", null);

        verify(userRepository)
                .findForAdminExport(
                        List.of(AccountStatus.ACTIVE, AccountStatus.SUSPENDED, AccountStatus.UNDER_REVIEW),
                        "%an\\_a\\%\\\\%");
    }

    @Test
    void elFiltroDeEstadoAceptaActiveOSuspended() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        service.export(superadmin.getId(), null, "suspended");

        verify(userRepository).findForAdminExport(List.of(AccountStatus.SUSPENDED), "%");
    }

    @Test
    void elFiltroDeEstadoAceptaUnderReview() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        service.export(superadmin.getId(), null, "under_review");

        verify(userRepository).findForAdminExport(List.of(AccountStatus.UNDER_REVIEW), "%");
    }

    @Test
    void lasCuentasEliminadasNoSeExportanNiPidiendolas() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.export(superadmin.getId(), null, "DELETED"))
                .isInstanceOf(InvalidAdminExportFilterException.class);
        assertThatThrownBy(() -> service.export(superadmin.getId(), null, "cualquiera"))
                .isInstanceOf(InvalidAdminExportFilterException.class);
        verify(userRepository, never()).findForAdminExport(any(), any());
    }

    @Test
    void unTextoDeFiltroDemasiadoLargoEsInvalido() {
        User superadmin = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.export(superadmin.getId(), "a".repeat(321), null))
                .isInstanceOf(InvalidAdminExportFilterException.class);
        verify(userRepository, never()).findForAdminExport(any(), any());
    }

    @Test
    void soloUnSuperadminActivoPuedeExportar() {
        for (User actor : List.of(
                user(Role.MODERATOR, AccountStatus.ACTIVE),
                user(Role.USER, AccountStatus.ACTIVE),
                user(Role.SUPERADMIN, AccountStatus.SUSPENDED))) {
            persisted(actor);
            assertThatThrownBy(() -> service.export(actor.getId(), null, null))
                    .isInstanceOf(AdminActionForbiddenException.class);
        }
        UUID unknown = UUID.randomUUID();
        assertThatThrownBy(() -> service.export(unknown, null, null)).isInstanceOf(AdminActionForbiddenException.class);
        verify(userRepository, never()).findForAdminExport(any(), any());
    }

    // --- buscador y detalle (#53/#160) ---

    @Test
    void buscarSinTextoListaTodoSinEliminadasDeAVeintePorPaginaYLoMasRecientePrimero() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        Page<User> expected = new PageImpl<>(List.of(user(Role.USER, AccountStatus.ACTIVE)));
        when(userRepository.searchForAdmin(any(), any(), any())).thenReturn(expected);

        assertThat(service.search(moderator.getId(), null, 0)).isSameAs(expected);
        assertThat(service.search(moderator.getId(), "   ", 0)).isSameAs(expected);

        Pageable firstPage = PageRequest.of(0, 20, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        verify(userRepository, Mockito.times(2)).searchForAdmin(AccountStatus.DELETED, "%", firstPage);
    }

    @Test
    void elTextoEsParcialSinMayusculasYEscapaComodines() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        when(userRepository.searchForAdmin(any(), any(), any())).thenReturn(Page.empty());

        service.search(moderator.getId(), "  An_A%\\  ", 3);

        verify(userRepository)
                .searchForAdmin(
                        eq(AccountStatus.DELETED),
                        eq("%an\\_a\\%\\\\%"),
                        Mockito.argThat(pageable -> pageable.getPageNumber() == 3 && pageable.getPageSize() == 20));
    }

    @Test
    void unUuidBuscaEsaCuentaPorIdExactoSinPasarPorElLike() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = persisted(user(Role.USER, AccountStatus.SUSPENDED));

        Page<User> result = service.search(
                moderator.getId(), "  " + target.getId().toString().toUpperCase() + " ", 0);

        assertThat(result.getContent()).containsExactly(target);
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getSize()).isEqualTo(20);
        verify(userRepository, never()).searchForAdmin(any(), any(), any());
    }

    @Test
    void unUuidDeUnaCuentaEliminadaOInexistenteDevuelveUnaPaginaVacia() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User deleted = persisted(user(Role.USER, AccountStatus.DELETED));
        UUID unknown = UUID.randomUUID();
        when(userRepository.findById(unknown)).thenReturn(Optional.empty());

        assertThat(service.search(moderator.getId(), deleted.getId().toString(), 0))
                .isEmpty();
        assertThat(service.search(moderator.getId(), unknown.toString(), 0).getTotalElements())
                .isZero();
    }

    @Test
    void unUuidEnUnaPaginaPosteriorNoRepiteLaCuenta() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = persisted(user(Role.USER, AccountStatus.ACTIVE));

        Page<User> second = service.search(moderator.getId(), target.getId().toString(), 1);

        assertThat(second.getContent()).isEmpty();
        assertThat(second.getTotalElements()).isEqualTo(1);
    }

    @Test
    void paginaNegativaDesdeElTopeYTextoDemasiadoLargoSonInvalidos() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        UUID actor = moderator.getId();

        assertThatThrownBy(() -> service.search(actor, null, -1)).isInstanceOf(InvalidAdminSearchException.class);
        // MAX_SEARCH_PAGE ya seria OFFSET 10000: el tope es exclusivo.
        assertThatThrownBy(() -> service.search(actor, null, AdminUserService.MAX_SEARCH_PAGE))
                .isInstanceOf(InvalidAdminSearchException.class);
        assertThatThrownBy(() -> service.search(actor, "a".repeat(321), 0))
                .isInstanceOf(InvalidAdminSearchException.class);
        verify(userRepository, never()).searchForAdmin(any(), any(), any());
    }

    @Test
    void laUltimaPaginaPermitidaEsLaAnteriorAlTope() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        when(userRepository.searchForAdmin(any(), any(), any())).thenReturn(Page.empty());

        service.search(moderator.getId(), null, AdminUserService.MAX_SEARCH_PAGE - 1);

        verify(userRepository)
                .searchForAdmin(
                        any(),
                        any(),
                        Mockito.argThat(pageable -> pageable.getOffset() == SearchCursor.MAX_OFFSET - 20));
    }

    @Test
    void buscarYVerElDetalleReleenElRolYElEstadoDelActorDesdeLaBase() {
        UUID target = UUID.randomUUID();
        for (User actor : List.of(
                user(Role.USER, AccountStatus.ACTIVE),
                user(Role.MODERATOR, AccountStatus.SUSPENDED),
                user(Role.SUPERADMIN, AccountStatus.UNDER_REVIEW))) {
            persisted(actor);
            assertThatThrownBy(() -> service.search(actor.getId(), null, 0))
                    .isInstanceOf(AdminActionForbiddenException.class);
            assertThatThrownBy(() -> service.detail(actor.getId(), target))
                    .isInstanceOf(AdminActionForbiddenException.class);
        }
        UUID unknown = UUID.randomUUID();
        assertThatThrownBy(() -> service.search(unknown, null, 0)).isInstanceOf(AdminActionForbiddenException.class);
        verify(userRepository, never()).searchForAdmin(any(), any(), any());
        Mockito.verifyNoInteractions(countsClient);
    }

    @Test
    void elDetalleSumaSeguidoresYPostsDeLosOtrosServicios() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = persisted(user(Role.USER, AccountStatus.SUSPENDED));
        when(countsClient.counts(target.getId())).thenReturn(new UserActivityCounts(7L, 12L));

        AdminUserDetail detail = service.detail(moderator.getId(), target.getId());

        assertThat(detail.user()).isSameAs(target);
        assertThat(detail.followersCount()).isEqualTo(7L);
        assertThat(detail.postsCount()).isEqualTo(12L);
    }

    @Test
    void siUnServicioNoRespondeElDetalleLlegaIgualConEseContadorEnNull() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User target = persisted(user(Role.USER, AccountStatus.ACTIVE));
        when(countsClient.counts(target.getId())).thenReturn(new UserActivityCounts(null, 4L));

        AdminUserDetail detail = service.detail(moderator.getId(), target.getId());

        assertThat(detail.user()).isSameAs(target);
        assertThat(detail.followersCount()).isNull();
        assertThat(detail.postsCount()).isEqualTo(4L);
    }

    @Test
    void elDetalleDeUnaCuentaEliminadaOInexistenteEsNoEncontradoSinConsultarContadores() {
        User moderator = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));
        User deleted = persisted(user(Role.USER, AccountStatus.DELETED));
        UUID unknown = UUID.randomUUID();
        when(userRepository.findById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.detail(moderator.getId(), deleted.getId()))
                .isInstanceOf(AdminTargetNotFoundException.class);
        assertThatThrownBy(() -> service.detail(moderator.getId(), unknown))
                .isInstanceOf(AdminTargetNotFoundException.class);
        Mockito.verifyNoInteractions(countsClient);
    }

    private void assertForbiddenSuspension(Role actorRole, Role targetRole) {
        User actor = persisted(user(actorRole, AccountStatus.ACTIVE));
        User target = lockable(user(targetRole, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.suspend(actor.getId(), target.getId(), "motivo"))
                .isInstanceOf(AdminActionForbiddenException.class);
        assertThat(target.getSuspensionReason()).isNull();
        verify(userService, never()).changeAccountStatus(any(), any());
    }

    private User persisted(User user) {
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    private User lockable(User user) {
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    private User user(Role role, AccountStatus status) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setRole(role);
        user.setStatus(status);
        user.setEmail("ana@udesa.edu.ar");
        user.setUsername("@ana");
        user.setUsernameNormalized("@ana");
        return user;
    }
}
