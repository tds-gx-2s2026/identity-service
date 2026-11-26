package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.service.AdminUserDetail;
import java.time.Instant;
import java.util.UUID;

/**
 * Detalle de usuario del Backoffice (#53/#160): los datos de {@link AdminUserResponse}
 * mas la fecha de registro, la ultima conexion (#172) y los contadores. Un contador
 * en null significa que el servicio que lo aporta no respondio.
 */
public record AdminUserDetailResponse(
        UUID id,
        String username,
        String email,
        String displayName,
        Role role,
        AccountStatus status,
        Instant createdAt,
        Instant lastLoginAt,
        String suspensionReason,
        Instant suspendedAt,
        UUID suspendedBy,
        Long followersCount,
        Long postsCount) {

    public static AdminUserDetailResponse from(AdminUserDetail detail) {
        User user = detail.user();
        return new AdminUserDetailResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getDisplayName(),
                user.getRole(),
                user.getStatus(),
                user.getCreatedAt(),
                user.getLastLoginAt(),
                user.getSuspensionReason(),
                user.getSuspendedAt(),
                user.getSuspendedBy(),
                detail.followersCount(),
                detail.postsCount());
    }
}
