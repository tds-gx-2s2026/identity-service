package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import java.time.Instant;
import java.util.UUID;

public record AdminUserResponse(
        UUID id,
        String username,
        String email,
        String displayName,
        Role role,
        AccountStatus status,
        String suspensionReason,
        Instant suspendedAt,
        UUID suspendedBy) {

    public static AdminUserResponse from(User user) {
        return new AdminUserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getDisplayName(),
                user.getRole(),
                user.getStatus(),
                user.getSuspensionReason(),
                user.getSuspendedAt(),
                user.getSuspendedBy());
    }
}
