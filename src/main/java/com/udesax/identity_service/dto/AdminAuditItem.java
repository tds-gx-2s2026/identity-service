package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.AdminAuditLog;
import java.time.Instant;
import java.util.UUID;

public record AdminAuditItem(
        Long id,
        Instant createdAt,
        UUID actorId,
        String actorEmail,
        AdminAuditAction action,
        UUID targetUserId,
        String targetUsername,
        String detail) {

    public static AdminAuditItem from(AdminAuditLog entry, String targetUsername) {
        return new AdminAuditItem(
                entry.getId(),
                entry.getCreatedAt(),
                entry.getActorId(),
                entry.getActorEmail(),
                entry.getAction(),
                entry.getTargetUserId(),
                targetUsername,
                entry.getDetail());
    }
}
