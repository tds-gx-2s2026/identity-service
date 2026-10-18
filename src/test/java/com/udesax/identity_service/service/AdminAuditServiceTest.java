package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.AdminAuditLog;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.repository.AdminAuditRepository;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class AdminAuditServiceTest {

    @Mock
    AdminAuditRepository auditRepository;

    @Mock
    UserRepository userRepository;

    AdminAuditService service;

    @BeforeEach
    void setUp() {
        service = new AdminAuditService(auditRepository, userRepository);
    }

    @Test
    void registraActorEmailAccionDestinoDetalleYHoraDelServicio() {
        User actor = new User();
        actor.setId(UUID.randomUUID());
        actor.setEmail("moderadora@udesa.edu.ar");
        UUID target = UUID.randomUUID();

        service.record(actor, AdminAuditAction.BLOQUEO_USUARIO, target, "&lt;b&gt;Spam&lt;/b&gt;");

        ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(auditRepository).insert(captor.capture());
        AdminAuditLog entry = captor.getValue();
        assertThat(entry.getId()).isNull();
        assertThat(entry.getActorId()).isEqualTo(actor.getId());
        assertThat(entry.getActorEmail()).isEqualTo("moderadora@udesa.edu.ar");
        assertThat(entry.getAction()).isEqualTo(AdminAuditAction.BLOQUEO_USUARIO);
        assertThat(entry.getTargetUserId()).isEqualTo(target);
        assertThat(entry.getDetail()).isEqualTo("&lt;b&gt;Spam&lt;/b&gt;");
        assertThat(entry.getCreatedAt()).isCloseTo(Instant.now(), within(Duration.ofSeconds(5)));
    }

    @Test
    void laFallaDeInsercionSePropaga() {
        User actor = new User();
        actor.setId(UUID.randomUUID());
        actor.setEmail("admin@udesa.edu.ar");
        var failure = new DataAccessResourceFailureException("sin conexión");
        doThrow(failure).when(auditRepository).insert(any());

        assertThatThrownBy(() -> service.record(actor, AdminAuditAction.EXPORTACION_USUARIOS, null, null))
                .isSameAs(failure);
    }

    @Test
    void listaLaPaginaDe20ConTotalesYResuelveHandlesActualesEnUnaConsulta() {
        User actor = superadmin();
        User active = user(AccountStatus.ACTIVE);
        active.setUsername("@actual");
        User suspended = user(AccountStatus.SUSPENDED);
        suspended.setUsername("@suspendida");
        User deleted = user(AccountStatus.DELETED);
        deleted.setUsername("@eliminada");
        UUID missingId = UUID.randomUUID();
        List<AdminAuditLog> entries = List.of(
                entry(actor, active.getId()),
                entry(actor, active.getId()),
                entry(actor, suspended.getId()),
                entry(actor, deleted.getId()),
                entry(actor, missingId),
                entry(actor, null));
        when(auditRepository.findPage(1, 20)).thenReturn(new PageImpl<>(entries, PageRequest.of(1, 20), 46));
        Set<UUID> targetIds = Set.of(active.getId(), suspended.getId(), deleted.getId(), missingId);
        when(userRepository.findAllById(targetIds)).thenReturn(List.of(active, suspended, deleted));

        var page = service.list(actor.getId(), 1);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.totalElements()).isEqualTo(46);
        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.items())
                .extracting("targetUsername")
                .containsExactly("@actual", "@actual", "@suspendida", null, null, null);
        assertThat(page.items().get(0).actorId()).isEqualTo(actor.getId());
        assertThat(page.items().get(0).actorEmail()).isEqualTo(actor.getEmail());
        assertThat(page.items().get(0).action()).isEqualTo(AdminAuditAction.BLOQUEO_USUARIO);
        assertThat(page.items().get(0).targetUserId()).isEqualTo(active.getId());
        assertThat(page.items().get(0).detail()).isEqualTo("&lt;b&gt;Spam&lt;/b&gt;");
        assertThat(page.items().get(0).createdAt()).isEqualTo(Instant.parse("2026-10-17T18:00:00Z"));
        verify(userRepository).findAllById(targetIds);
    }

    @ParameterizedTest
    @CsvSource({"USER, ACTIVE", "MODERATOR, ACTIVE", "SUPERADMIN, SUSPENDED", "SUPERADMIN, DELETED"})
    void soloUnSuperadminActivoLeidoDeLaBasePuedeListar(Role role, AccountStatus status) {
        User actor = superadmin();
        actor.setRole(role);
        actor.setStatus(status);

        assertThatThrownBy(() -> service.list(actor.getId(), 0)).isInstanceOf(AdminActionForbiddenException.class);
        verifyNoInteractions(auditRepository);
    }

    @Test
    void actorInexistenteNoPuedeListar() {
        assertThatThrownBy(() -> service.list(UUID.randomUUID(), 0)).isInstanceOf(AdminActionForbiddenException.class);
        verifyNoInteractions(auditRepository);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 100000, Integer.MAX_VALUE})
    void rechazaPaginaFueraDeRango(int page) {
        assertThatThrownBy(() -> service.list(UUID.randomUUID(), page)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(auditRepository);
    }

    @Test
    void paginaVaciaConservaTotalesYNoConsultaDestinos() {
        User actor = superadmin();
        when(auditRepository.findPage(99999, 20)).thenReturn(new PageImpl<>(List.of(), PageRequest.of(99999, 20), 4));

        var page = service.list(actor.getId(), 99999);

        assertThat(page.items()).isEmpty();
        assertThat(page.totalElements()).isEqualTo(4);
        assertThat(page.totalPages()).isEqualTo(1);
        verify(userRepository, never()).findAllById(any());
    }

    @Test
    void exportacionNoTieneHandleNiConsultaDestinos() {
        User actor = superadmin();
        when(auditRepository.findPage(0, 20)).thenReturn(new PageImpl<>(List.of(entry(actor, null))));

        assertThat(service.list(actor.getId(), 0).items().get(0).targetUsername())
                .isNull();
        verify(userRepository, never()).findAllById(any());
    }

    private User superadmin() {
        User actor = user(AccountStatus.ACTIVE);
        actor.setRole(Role.SUPERADMIN);
        actor.setEmail("root@udesa.edu.ar");
        when(userRepository.findById(actor.getId())).thenReturn(Optional.of(actor));
        return actor;
    }

    private User user(AccountStatus status) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setStatus(status);
        return user;
    }

    private AdminAuditLog entry(User actor, UUID target) {
        return new AdminAuditLog(
                Instant.parse("2026-10-17T18:00:00Z"),
                actor.getId(),
                actor.getEmail(),
                AdminAuditAction.BLOQUEO_USUARIO,
                target,
                "&lt;b&gt;Spam&lt;/b&gt;");
    }
}
