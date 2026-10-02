package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.time.Instant;
import java.util.UUID;

/**
 * Proyección que Identity comparte con otros servicios para construir un perfil.
 * Excluye deliberadamente email, credenciales, estado administrativo y cualquier
 * otro dato privado de la cuenta.
 */
public record PublicProfileResponse(
        UUID id,
        String username,
        String displayName,
        String bio,
        String avatarUrl,
        String headerUrl,
        Instant createdAt,
        boolean isPrivate) {

    public static PublicProfileResponse from(User user) {
        return new PublicProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getBio(),
                MediaUrls.avatar(user),
                MediaUrls.media(user.getHeaderKey()),
                user.getCreatedAt(),
                user.isPrivate());
    }
}
