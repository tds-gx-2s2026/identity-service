package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.util.UUID;

/** Proyección mínima para resolver una mención: id y username canónico. */
public record UsernameLookupResponse(UUID id, String username) {

    public static UsernameLookupResponse from(User user) {
        return new UsernameLookupResponse(user.getId(), user.getUsername());
    }
}
