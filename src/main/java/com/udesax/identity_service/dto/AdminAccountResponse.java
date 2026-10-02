package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import java.time.Instant;
import java.util.UUID;

public record AdminAccountResponse(
        UUID id,
        String email,
        String username,
        String displayName,
        Role role,
        AccountStatus status,
        boolean mustChangePassword,
        Instant temporaryPasswordExpiresAt) {

    public static AdminAccountResponse from(User user) {
        return new AdminAccountResponse(
                user.getId(),
                user.getEmail(),
                user.getUsername(),
                user.getDisplayName(),
                user.getRole(),
                user.getStatus(),
                user.isMustChangePassword(),
                user.getTemporaryPasswordExpiresAt());
    }
}
