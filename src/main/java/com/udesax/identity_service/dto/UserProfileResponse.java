package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String email,
        String username,
        String displayName,
        String bio,
        String avatarUrl,
        String headerUrl,
        boolean isPrivate) {

    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getEmail(),
                user.getUsername(),
                user.getDisplayName(),
                user.getBio(),
                MediaUrls.avatar(user),
                MediaUrls.media(user.getHeaderKey()),
                user.isPrivate());
    }
}
