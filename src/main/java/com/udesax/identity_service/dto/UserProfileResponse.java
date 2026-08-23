package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.util.UUID;

public record UserProfileResponse(UUID id, String email, String username, String displayName,
        String bio, String avatarUrl, String headerUrl) {

    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(user.getId(), user.getEmail(), user.getUsername(),
                user.getDisplayName(), user.getBio(), avatarUrl(user),
                mediaUrl(user.getHeaderKey()));
    }

    private static String avatarUrl(User user) {
        return user.getAvatarKey() == null ? "/media/default-avatar.svg" : mediaUrl(user.getAvatarKey());
    }

    private static String mediaUrl(String key) {
        return key == null ? null : "/media/" + key;
    }
}
