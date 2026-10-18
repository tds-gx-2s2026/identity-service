package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.AdminAuditItem;
import com.udesax.identity_service.dto.AdminAuditPage;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.AdminAuditLog;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.repository.AdminAuditRepository;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuditService {

    private static final int PAGE_SIZE = 20;
    private static final int MAX_PAGE = 99999;

    private final AdminAuditRepository auditRepository;
    private final UserRepository userRepository;

    // Se suma a la transacción de la acción; nunca registra por separado.
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(User actor, AdminAuditAction action, UUID targetUserId, String detail) {
        auditRepository.insert(
                new AdminAuditLog(Instant.now(), actor.getId(), actor.getEmail(), action, targetUserId, detail));
    }

    @Transactional(readOnly = true)
    public AdminAuditPage list(UUID actorId, int page) {
        if (page < 0 || page > MAX_PAGE) {
            throw new IllegalArgumentException("La página debe estar entre 0 y 99999");
        }
        userRepository
                .findById(actorId)
                .filter(user -> user.getRole() == Role.SUPERADMIN)
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(
                        () -> new AdminActionForbiddenException("Solo un SuperAdmin activo puede consultar auditoría"));

        Page<AdminAuditLog> entries = auditRepository.findPage(page, PAGE_SIZE);
        Set<UUID> targetIds = entries.stream()
                .map(AdminAuditLog::getTargetUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // Una consulta por página; nunca se conserva el handle de una cuenta eliminada.
        Map<UUID, String> usernames = targetIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(targetIds).stream()
                        .filter(user -> user.getStatus() != AccountStatus.DELETED)
                        .collect(Collectors.toMap(User::getId, User::getUsername));
        return new AdminAuditPage(
                entries.stream()
                        .map(entry -> AdminAuditItem.from(
                                entry, entry.getTargetUserId() == null ? null : usernames.get(entry.getTargetUserId())))
                        .toList(),
                page,
                PAGE_SIZE,
                entries.getTotalElements(),
                entries.getTotalPages());
    }
}
