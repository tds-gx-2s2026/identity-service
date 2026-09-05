package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.util.UUID;

public record FeedProfileResponse(UUID id, String username, String displayName, String avatarUrl) {

    public static FeedProfileResponse from(User user) {
        String avatarUrl = user.getAvatarKey() == null
                ? "/media/default-avatar.svg"
                : "/media/" + user.getAvatarKey();
        return new FeedProfileResponse(user.getId(), user.getUsername(), user.getDisplayName(), avatarUrl);
    }
}
