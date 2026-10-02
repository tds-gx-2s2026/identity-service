package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.util.UUID;

public record UserPrivacyResponse(UUID id, boolean isPrivate) {

    public static UserPrivacyResponse from(User user) {
        return new UserPrivacyResponse(user.getId(), user.isPrivate());
    }
}
