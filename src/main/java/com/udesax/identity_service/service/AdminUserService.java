package com.udesax.identity_service.service;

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
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

/**
 * Bloqueo administrativo (#54/#162). Se mapea al estado SUSPENDED existente:
 * no tiene nada que ver con el bloqueo usuario-a-usuario de social-service.
 *
 * <p>Reglas acordadas por el equipo: MODERATOR y SUPERADMIN pueden suspender;
 * un moderador solo puede actuar sobre usuarios regulares; un superadmin
 * tambien sobre moderadores; nadie sobre su propia cuenta. Superadmin sobre
 * otro superadmin no esta decidido y falla cerrado.
 */
@Service
@RequiredArgsConstructor
public class AdminUserService {

    private static final List<AccountStatus> EXPORTABLE_STATUSES =
            List.of(AccountStatus.ACTIVE, AccountStatus.SUSPENDED, AccountStatus.UNDER_REVIEW);
    // Largo maximo de un email (columna users.email).
    private static final int MAX_QUERY_LENGTH = 320;
    private static final int SEARCH_PAGE_SIZE = 20;
    // Mismo tope de offset que la busqueda de la app (SearchCursor.MAX_OFFSET):
    // OFFSET N obliga a Postgres a generar y descartar N filas.
    public static final int MAX_SEARCH_PAGE = SearchCursor.MAX_OFFSET / SEARCH_PAGE_SIZE;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserRepository userRepository;
    private final UserService userService;
    private final AdminAuditService adminAuditService;
    private final UserCsvExporter userCsvExporter;
    private final AdminUserCountsClient countsClient;

    @Transactional
    public User suspend(UUID actorId, UUID targetId, String reason) {
        // El controller ya valida el motivo; esto es el backstop del servicio (CA.1).
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("El motivo del bloqueo es obligatorio");
        }
        User actor = requireAdmin(actorId);
        User target = manageableTarget(actor, targetId);
        if (target.getStatus() == AccountStatus.SUSPENDED) {
            // No se pisa el motivo ni el autor de la suspension vigente.
            throw new AccountStatusConflictException("La cuenta ya está suspendida");
        }

        target.setSuspensionReason(HtmlUtils.htmlEscape(reason.trim(), "UTF-8"));
        target.setSuspendedAt(Instant.now());
        target.setSuspendedBy(actorId);
        // changeAccountStatus revoca todas las sesiones y refresh tokens: con eso
        // el access token vigente deja de validar en el request siguiente (CA.2).
        userService.changeAccountStatus(targetId, AccountStatus.SUSPENDED);
        adminAuditService.record(actor, AdminAuditAction.BLOQUEO_USUARIO, targetId, target.getSuspensionReason());
        return target;
    }

    @Transactional
    public User reactivate(UUID actorId, UUID targetId) {
        User actor = requireAdmin(actorId);
        User target = manageableTarget(actor, targetId);
        if (target.getStatus() != AccountStatus.SUSPENDED) {
            throw new AccountStatusConflictException("La cuenta no está suspendida");
        }

        // Se conservan los datos de la última suspensión; el historial queda en auditoría.
        // Las sesiones revocadas al suspender no reviven: el usuario vuelve a loguearse.
        userService.changeAccountStatus(targetId, AccountStatus.ACTIVE);
        adminAuditService.record(actor, AdminAuditAction.DESBLOQUEO_USUARIO, targetId, null);
        return target;
    }

    /**
     * Busqueda exacta por ID, email o handle (con o sin "@"), sin el buscador
     * agregado de #53. Devuelve cuentas suspendidas para poder reactivarlas.
     */
    @Transactional(readOnly = true)
    public User lookup(String query) {
        if (query == null || query.isBlank()) {
            throw new InvalidAdminLookupException();
        }
        String normalized = query.trim().toLowerCase();
        return find(normalized)
                .filter(user -> user.getStatus() != AccountStatus.DELETED)
                .orElseThrow(AdminTargetNotFoundException::new);
    }

    /**
     * Exportacion CSV (#57/#169), exclusiva de SUPERADMIN. Filtro opcional por
     * texto (parcial, sin mayusculas, sobre email o handle) y por estado ACTIVE,
     * SUSPENDED o UNDER_REVIEW. Las cuentas eliminadas nunca se exportan: el usuario pidio
     * borrar su informacion (E.1 H4).
     */
    @Transactional
    public byte[] export(UUID actorId, String query, String status) {
        // Rol y estado actuales del actor, no los del JWT: falla cerrado.
        User actor = userRepository
                .findById(actorId)
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .filter(user -> user.getRole() == Role.SUPERADMIN)
                .orElseThrow(() -> new AdminActionForbiddenException("La exportación es exclusiva de superadmin"));
        List<User> users = userRepository.findForAdminExport(
                exportStatuses(status), containsPattern(query, InvalidAdminExportFilterException::new));
        byte[] csv = userCsvExporter.export(users);
        adminAuditService.record(actor, AdminAuditAction.EXPORTACION_USUARIOS, null, null);
        return csv;
    }

    /**
     * Buscador del Backoffice (#53/#160): texto parcial y sin mayusculas sobre
     * email o handle, todos los roles y estados salvo DELETED, paginas
     * numeradas de 20 con lo registrado mas recientemente primero. Sin texto
     * lista todo. Un UUID busca esa cuenta por id exacto (D10 de la spec), para
     * poder pegar un id sacado de un log o de una denuncia.
     */
    @Transactional(readOnly = true)
    public Page<User> search(UUID actorId, String query, int page) {
        requireAdmin(actorId);
        // El tope es exclusivo: MAX_SEARCH_PAGE ya seria OFFSET SearchCursor.MAX_OFFSET.
        if (page < 0 || page >= MAX_SEARCH_PAGE) {
            throw new InvalidAdminSearchException();
        }
        PageRequest pageRequest = PageRequest.of(page, SEARCH_PAGE_SIZE, NEWEST_FIRST);
        Optional<UUID> id = query == null ? Optional.empty() : parseUuid(query.trim());
        if (id.isPresent()) {
            List<User> match = userRepository
                    .findById(id.get())
                    .filter(user -> user.getStatus() != AccountStatus.DELETED)
                    .map(List::of)
                    .orElse(List.of());
            List<User> content = page == 0 ? match : List.of();
            return new PageImpl<>(content, pageRequest, match.size());
        }
        String pattern = containsPattern(query, InvalidAdminSearchException::new);
        return userRepository.searchForAdmin(AccountStatus.DELETED, pattern, pageRequest);
    }

    /**
     * Detalle de una cuenta para el Backoffice (#53/#160) con seguidores y posts.
     * Sin @Transactional a proposito: no tiene sentido retener una conexion de la
     * base mientras se espera a social y a post. Un contador que no llega viaja
     * en null; el resto del detalle se muestra igual.
     */
    public AdminUserDetail detail(UUID actorId, UUID id) {
        requireAdmin(actorId);
        User user = userRepository
                .findById(id)
                .filter(candidate -> candidate.getStatus() != AccountStatus.DELETED)
                .orElseThrow(AdminTargetNotFoundException::new);
        UserActivityCounts counts = countsClient.counts(id);
        return new AdminUserDetail(user, counts.followers(), counts.posts());
    }

    private List<AccountStatus> exportStatuses(String status) {
        if (status == null || status.isBlank()) {
            return EXPORTABLE_STATUSES;
        }
        return EXPORTABLE_STATUSES.stream()
                .filter(candidate -> candidate.name().equalsIgnoreCase(status.trim()))
                .map(List::of)
                .findFirst()
                .orElseThrow(InvalidAdminExportFilterException::new);
    }

    private String containsPattern(String query, Supplier<RuntimeException> invalid) {
        if (query == null || query.isBlank()) {
            return "%";
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_QUERY_LENGTH) {
            throw invalid.get();
        }
        return "%" + SearchQuery.escapeLike(normalized) + "%";
    }

    private Optional<User> find(String normalized) {
        Optional<UUID> id = parseUuid(normalized);
        if (id.isPresent()) {
            return userRepository.findById(id.get());
        }
        if (normalized.startsWith("@")) {
            return userRepository.findByUsernameNormalized(normalized);
        }
        if (normalized.contains("@")) {
            return userRepository.findByEmail(normalized);
        }
        return userRepository.findByUsernameNormalized("@" + normalized);
    }

    private Optional<UUID> parseUuid(String value) {
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    private User requireAdmin(UUID actorId) {
        // Rol y estado actuales del actor, no los del JWT: falla cerrado si cambiaron.
        return userRepository
                .findById(actorId)
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .filter(user -> user.getRole() != Role.USER)
                .orElseThrow(() -> new AdminActionForbiddenException("Se requiere rol administrativo"));
    }

    private User manageableTarget(User actor, UUID targetId) {
        UUID actorId = actor.getId();
        if (actorId.equals(targetId)) {
            throw new AdminActionForbiddenException("No podés cambiar el estado de tu propia cuenta");
        }

        // Mismo lock que changeAccountStatus, tomado antes de chequear el estado.
        User target = userRepository
                .findByIdForUpdate(targetId)
                .filter(user -> user.getStatus() != AccountStatus.DELETED)
                .orElseThrow(AdminTargetNotFoundException::new);
        if (!canManage(actor.getRole(), target.getRole())) {
            throw new AdminActionForbiddenException(
                    actor.getRole() == Role.MODERATOR
                            ? "Un moderador solo puede cambiar el estado de usuarios regulares"
                            : "No se puede cambiar el estado de otro superadmin");
        }
        return target;
    }

    private boolean canManage(Role actor, Role target) {
        return switch (target) {
            case USER -> true;
            case MODERATOR -> actor == Role.SUPERADMIN;
            case SUPERADMIN -> false;
        };
    }
}
