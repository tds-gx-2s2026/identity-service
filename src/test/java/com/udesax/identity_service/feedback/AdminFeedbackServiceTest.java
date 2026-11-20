package com.udesax.identity_service.feedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class AdminFeedbackServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-19T12:00:00Z");

    private final FeedbackRepository reports = mock(FeedbackRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AdminFeedbackService service =
            new AdminFeedbackService(reports, users, Clock.fixed(NOW, ZoneOffset.UTC));

    private User admin;

    @BeforeEach
    void setUp() {
        admin = user(Role.MODERATOR, AccountStatus.ACTIVE, "@mod");
        when(users.findById(admin.getId())).thenReturn(Optional.of(admin));
    }

    @Test
    void listaLaPaginaConElAutorHidratado() {
        User author = user(Role.USER, AccountStatus.SUSPENDED, "@ana");
        Feedback report = report(author.getId(), FeedbackStatus.READ);
        when(reports.findInbox(FeedbackInboxFilter.OPEN.statuses(), PageRequest.of(1, 20)))
                .thenReturn(new PageImpl<>(List.of(report), PageRequest.of(1, 20), 21));
        when(users.findAllById(any())).thenReturn(List.of(author));

        AdminFeedbackPage page = service.list(admin.getId(), FeedbackInboxFilter.OPEN, 1);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.totalElements()).isEqualTo(21);
        assertThat(page.totalPages()).isEqualTo(2);
        AdminFeedbackItem item = page.items().get(0);
        assertThat(item.username()).isEqualTo("@ana");
        assertThat(item.userStatus()).isEqualTo(AccountStatus.SUSPENDED);
        assertThat(item.status()).isEqualTo(FeedbackStatus.READ);
        assertThat(item.content()).isEqualTo("Se cierra la app");
    }

    @Test
    void elAutorEliminadoNoExponeSuHandleYUnoInexistenteQuedaSinDatos() {
        User deleted = user(Role.USER, AccountStatus.DELETED, "@borrada");
        UUID missing = UUID.randomUUID();
        when(reports.findInbox(any(), any()))
                .thenReturn(new PageImpl<>(
                        List.of(report(deleted.getId(), FeedbackStatus.NEW), report(missing, FeedbackStatus.NEW))));
        when(users.findAllById(any())).thenReturn(List.of(deleted));

        List<AdminFeedbackItem> items =
                service.list(admin.getId(), FeedbackInboxFilter.ALL, 0).items();

        assertThat(items.get(0).username()).isNull();
        assertThat(items.get(0).userStatus()).isEqualTo(AccountStatus.DELETED);
        assertThat(items.get(1).username()).isNull();
        assertThat(items.get(1).userStatus()).isNull();
    }

    @Test
    void paginaVaciaNoConsultaAutores() {
        when(reports.findInbox(any(), any())).thenReturn(new PageImpl<>(List.of()));

        assertThat(service.list(admin.getId(), FeedbackInboxFilter.RESOLVED, 0).items())
                .isEmpty();
        verify(users, org.mockito.Mockito.never()).findAllById(any());
    }

    @Test
    void paginaFueraDeRangoEsInvalida() {
        assertThatThrownBy(() -> service.list(admin.getId(), FeedbackInboxFilter.OPEN, -1))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(reports);
    }

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void unAdministradorNoActivoRecibe403(AccountStatus status) {
        admin.setStatus(status);

        assertThatThrownBy(() -> service.list(admin.getId(), FeedbackInboxFilter.OPEN, 0))
                .isInstanceOf(AdminActionForbiddenException.class);
        assertThatThrownBy(() -> service.resolve(admin.getId(), UUID.randomUUID()))
                .isInstanceOf(AdminActionForbiddenException.class);
        verifyNoInteractions(reports);
    }

    @Test
    void unUsuarioComunRecibe403AunqueElTokenDigaOtraCosa() {
        admin.setRole(Role.USER);

        assertThatThrownBy(() -> service.markRead(admin.getId(), UUID.randomUUID()))
                .isInstanceOf(AdminActionForbiddenException.class);
    }

    @Test
    void marcarLeidoUsaLaHoraDelServicioYDevuelveElEstadoActual() {
        Feedback report = report(UUID.randomUUID(), FeedbackStatus.READ);
        when(reports.markRead(report.getId(), admin.getId(), NOW)).thenReturn(1);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));

        assertThat(service.markRead(admin.getId(), report.getId()).status()).isEqualTo(FeedbackStatus.READ);
    }

    @Test
    void marcarLeidoDosVecesEsIdempotente() {
        Feedback report = report(UUID.randomUUID(), FeedbackStatus.READ);
        when(reports.markRead(eq(report.getId()), any(), any())).thenReturn(0);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));

        assertThat(service.markRead(admin.getId(), report.getId()).status()).isEqualTo(FeedbackStatus.READ);
    }

    @Test
    void marcarLeidoUnResueltoDevuelve409() {
        Feedback report = report(UUID.randomUUID(), FeedbackStatus.RESOLVED);
        when(reports.markRead(eq(report.getId()), any(), any())).thenReturn(0);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));

        assertThatThrownBy(() -> service.markRead(admin.getId(), report.getId()))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void resolverDevuelveElReporteResuelto() {
        Feedback report = report(UUID.randomUUID(), FeedbackStatus.RESOLVED);
        when(reports.resolve(report.getId(), admin.getId(), NOW)).thenReturn(1);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));

        assertThat(service.resolve(admin.getId(), report.getId()).status()).isEqualTo(FeedbackStatus.RESOLVED);
    }

    @Test
    void resolverDosVecesDevuelve409() {
        Feedback report = report(UUID.randomUUID(), FeedbackStatus.RESOLVED);
        when(reports.resolve(eq(report.getId()), any(), any())).thenReturn(0);
        when(reports.findById(report.getId())).thenReturn(Optional.of(report));

        assertThatThrownBy(() -> service.resolve(admin.getId(), report.getId()))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void accionesSobreUnReporteInexistenteDevuelven404() {
        UUID missing = UUID.randomUUID();
        when(reports.findById(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.markRead(admin.getId(), missing))
                .isInstanceOf(FeedbackNotFoundException.class);
        assertThatThrownBy(() -> service.resolve(admin.getId(), missing)).isInstanceOf(FeedbackNotFoundException.class);
    }

    private static User user(Role role, AccountStatus status, String username) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setRole(role);
        user.setStatus(status);
        user.setUsername(username);
        return user;
    }

    private static Feedback report(UUID author, FeedbackStatus status) {
        Feedback report = new Feedback();
        report.setId(UUID.randomUUID());
        report.setUserId(author);
        report.setContent("Se cierra la app");
        report.setPlatform("android");
        report.setAppVersion("1.4.0");
        report.setCreatedAt(NOW.minusSeconds(60));
        report.setNextAttemptAt(NOW);
        report.setStatus(status);
        return report;
    }
}
