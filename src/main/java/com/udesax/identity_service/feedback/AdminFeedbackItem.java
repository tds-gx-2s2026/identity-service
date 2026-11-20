package com.udesax.identity_service.feedback;

import com.udesax.identity_service.entity.AccountStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Un reporte de la bandeja (#61, CA.1). username es null si la cuenta se
 * elimino (no se conserva el handle de una cuenta eliminada) o ya no existe;
 * userStatus es null solo en ese ultimo caso.
 */
public record AdminFeedbackItem(
        UUID id,
        UUID userId,
        String username,
        AccountStatus userStatus,
        String content,
        String platform,
        String appVersion,
        FeedbackStatus status,
        Instant createdAt,
        Instant readAt,
        Instant resolvedAt,
        UUID resolvedBy) {}
