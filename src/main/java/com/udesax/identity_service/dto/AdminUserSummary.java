package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import java.time.Instant;
import java.util.UUID;

/**
 * Fila de la tabla del buscador del Backoffice (#53/#160). {@code lastLoginAt} es el
 * último inicio de sesión exitoso (#172), o null si no entró desde que se registra.
 */
public record AdminUserSummary(
        UUID id,
        String username,
        String email,
        String displayName,
        Role role,
        AccountStatus status,
        Instant createdAt,
        Instant lastLoginAt) {

    public static AdminUserSummary from(User user) {
        return new AdminUserSummary(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getDisplayName(),
                user.getRole(),
                user.getStatus(),
                user.getCreatedAt(),
                user.getLastLoginAt());
    }
}
