package com.udesax.identity_service.dto;

import com.udesax.identity_service.service.AuthenticatedSession;

import java.util.UUID;

public record AccessValidationResponse(UUID sub, String role, UUID sid) {

    public static AccessValidationResponse from(AuthenticatedSession session) {
        return new AccessValidationResponse(
                session.sub(), session.role().name(), session.sid());
    }
}
