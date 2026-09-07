package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;

public final class MediaUrls {

    private static final String DEFAULT_AVATAR_URL = "/media/default-avatar.svg";

    private MediaUrls() {
    }

    public static String avatar(User user) {
        return user.getAvatarKey() == null ? DEFAULT_AVATAR_URL : media(user.getAvatarKey());
    }

    public static String media(String key) {
        return key == null ? null : "/media/" + key;
    }
}
