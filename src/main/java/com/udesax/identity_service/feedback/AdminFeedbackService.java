package com.udesax.identity_service.feedback;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Bandeja de feedback del backoffice (#61). Lee los reportes que guarda #16 y
 * los marca como leidos o resueltos; nunca los borra, asi que el reporte
 * sobrevive a la baja o el bloqueo de su autor (CA.3).
 */
@Service
@RequiredArgsConstructor
public class AdminFeedbackService {

    static final int PAGE_SIZE = 20;
    static final int MAX_PAGE = 99999;
    private static final Set<Role> ADMIN_ROLES = Set.of(Role.MODERATOR, Role.SUPERADMIN);

    private final FeedbackRepository reports;
    private final UserRepository users;
    private final Clock feedbackClock;

    @Transactional(readOnly = true)
    public AdminFeedbackPage list(UUID actorId, FeedbackInboxFilter filter, int page) {
        if (page < 0 || page > MAX_PAGE) {
            throw new IllegalArgumentException("La página debe estar entre 0 y 99999");
        }
        requireActiveAdmin(actorId);

        Page<Feedback> entries = reports.findInbox(filter.statuses(), PageRequest.of(page, PAGE_SIZE));
        Set<UUID> authorIds = entries.stream().map(Feedback::getUserId).collect(Collectors.toSet());
        // Una consulta por página para los autores, como en auditoría.
        Map<UUID, User> authors = authorIds.isEmpty()
                ? Map.of()
                : users.findAllById(authorIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        return new AdminFeedbackPage(
                entries.stream()
                        .map(entry -> toItem(entry, authors.get(entry.getUserId())))
                        .toList(),
                page,
                PAGE_SIZE,
                entries.getTotalElements(),
                entries.getTotalPages());
    }

    /** Idempotente para uno ya leído; 409 si ya está resuelto, porque leerlo lo reabriría. */
    @Transactional
    public AdminFeedbackItem markRead(UUID actorId, UUID feedbackId) {
        requireActiveAdmin(actorId);
        int changed = reports.markRead(feedbackId, actorId, feedbackClock.instant());
        Feedback current = reports.findById(feedbackId).orElseThrow(FeedbackNotFoundException::new);
        if (changed == 0 && current.getStatus() == FeedbackStatus.RESOLVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El reporte ya está resuelto");
        }
        return toItem(current, users.findById(current.getUserId()).orElse(null));
    }

    /** Lo saca de la bandeja principal. El segundo de dos administradores simultáneos recibe 409. */
    @Transactional
    public AdminFeedbackItem resolve(UUID actorId, UUID feedbackId) {
        requireActiveAdmin(actorId);
        int changed = reports.resolve(feedbackId, actorId, feedbackClock.instant());
        Feedback current = reports.findById(feedbackId).orElseThrow(FeedbackNotFoundException::new);
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El reporte ya está resuelto");
        }
        return toItem(current, users.findById(current.getUserId()).orElse(null));
    }

    /** Spring Security ya filtra por rol del token; esto revalida contra la base (ADR 0003). */
    private void requireActiveAdmin(UUID actorId) {
        users.findById(actorId)
                .filter(user -> ADMIN_ROLES.contains(user.getRole()))
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(
                        () -> new AdminActionForbiddenException("Solo un administrador activo puede ver el feedback"));
    }

    static AdminFeedbackItem toItem(Feedback entry, User author) {
        // Nunca se expone el handle de una cuenta eliminada.
        String username = author == null || author.getStatus() == AccountStatus.DELETED ? null : author.getUsername();
        return new AdminFeedbackItem(
                entry.getId(),
                entry.getUserId(),
                username,
                author == null ? null : author.getStatus(),
                entry.getContent(),
                entry.getPlatform(),
                entry.getAppVersion(),
                entry.getStatus(),
                entry.getCreatedAt(),
                entry.getReadAt(),
                entry.getResolvedAt(),
                entry.getResolvedBy());
    }
}
