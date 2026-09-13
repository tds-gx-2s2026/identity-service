package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.util.UUID;

public record FeedProfileResponse(
        UUID id,
        String username,
        String displayName,
        String avatarUrl,
        boolean isPrivate) {

    public static FeedProfileResponse from(User user) {
        return new FeedProfileResponse(user.getId(), user.getUsername(), user.getDisplayName(),
                MediaUrls.avatar(user), user.isPrivate());
    }
}
