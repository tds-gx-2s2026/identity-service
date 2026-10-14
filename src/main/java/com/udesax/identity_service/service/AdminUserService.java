package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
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
            List.of(AccountStatus.ACTIVE, AccountStatus.SUSPENDED);
    // Largo maximo de un email (columna users.email).
    private static final int MAX_QUERY_LENGTH = 320;
    private static final int SEARCH_PAGE_SIZE = 20;
    // Mismo tope de offset que la busqueda de la app (SearchCursor.MAX_OFFSET):
    // OFFSET N obliga a Postgres a generar y descartar N filas.
    public static final int MAX_SEARCH_PAGE = SearchCursor.MAX_OFFSET / SEARCH_PAGE_SIZE;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserRepository userRepository;
    private final UserService userService;
    private final AdminUserCountsClient countsClient;

    @Transactional
    public User suspend(UUID actorId, UUID targetId, String reason) {
        // El controller ya valida el motivo; esto es el backstop del servicio (CA.1).
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("El motivo del bloqueo es obligatorio");
        }
        User target = manageableTarget(actorId, targetId);
        if (target.getStatus() == AccountStatus.SUSPENDED) {
            // No se pisa el motivo ni el autor de la suspension vigente.
            throw new AccountStatusConflictException("La cuenta ya está suspendida");
        }

        target.setSuspensionReason(HtmlUtils.htmlEscape(reason.trim()));
        target.setSuspendedAt(Instant.now());
        target.setSuspendedBy(actorId);
        // changeAccountStatus revoca todas las sesiones y refresh tokens: con eso
        // el access token vigente deja de validar en el request siguiente (CA.2).
        userService.changeAccountStatus(targetId, AccountStatus.SUSPENDED);
        return target;
    }

    @Transactional
    public User reactivate(UUID actorId, UUID targetId) {
        User target = manageableTarget(actorId, targetId);
        if (target.getStatus() != AccountStatus.SUSPENDED) {
            throw new AccountStatusConflictException("La cuenta no está suspendida");
        }

        // Se conservan motivo, autor y fecha de la ultima suspension: hasta que
        // existan los audit logs (#55) son el unico registro del porque. Una
        // nueva suspension los reemplaza.
        // Las sesiones revocadas al suspender no reviven: el usuario vuelve a loguearse.
        userService.changeAccountStatus(targetId, AccountStatus.ACTIVE);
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
     * texto (parcial, sin mayusculas, sobre email o handle) y por estado ACTIVE
     * o SUSPENDED. Las cuentas eliminadas nunca se exportan: el usuario pidio
     * borrar su informacion (E.1 H4).
     */
    @Transactional(readOnly = true)
    public List<User> export(UUID actorId, String query, String status) {
        // Rol y estado actuales del actor, no los del JWT: falla cerrado.
        userRepository
                .findById(actorId)
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .filter(user -> user.getRole() == Role.SUPERADMIN)
                .orElseThrow(() -> new AdminActionForbiddenException("La exportación es exclusiva de superadmin"));
        return userRepository.findForAdminExport(
                exportStatuses(status), containsPattern(query, InvalidAdminExportFilterException::new));
    }

    /**
     * Buscador del Backoffice (#53/#160): texto parcial y sin mayusculas sobre
     * email o handle, todos los roles y estados salvo DELETED, paginas
     * numeradas de 20 con lo registrado mas recientemente primero. Sin texto
     * lista todo.
     */
    @Transactional(readOnly = true)
    public Page<User> search(String query, int page) {
        if (page < 0 || page > MAX_SEARCH_PAGE) {
            throw new InvalidAdminSearchException();
        }
        String pattern = containsPattern(query, InvalidAdminSearchException::new);
        return userRepository.searchForAdmin(
                AccountStatus.DELETED, pattern, PageRequest.of(page, SEARCH_PAGE_SIZE, NEWEST_FIRST));
    }

    /**
     * Detalle de una cuenta para el Backoffice (#53/#160) con seguidores y posts.
     * Sin @Transactional a proposito: no tiene sentido retener una conexion de la
     * base mientras se espera a social y a post. Un contador que no llega viaja
     * en null; el resto del detalle se muestra igual.
     */
    public AdminUserDetail detail(UUID id) {
        User user = userRepository
                .findById(id)
                .filter(candidate -> candidate.getStatus() != AccountStatus.DELETED)
                .orElseThrow(AdminTargetNotFoundException::new);
        return new AdminUserDetail(user, countsClient.followersCount(id), countsClient.postsCount(id));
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

    private User manageableTarget(UUID actorId, UUID targetId) {
        // Rol y estado actuales del actor, no los del JWT: falla cerrado si cambiaron.
        User actor = userRepository
                .findById(actorId)
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .filter(user -> user.getRole() != Role.USER)
                .orElseThrow(() -> new AdminActionForbiddenException("Se requiere rol administrativo"));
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
