package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.Role;

import java.util.UUID;

public record AuthenticatedSession(UUID sub, Role role, UUID sid) {
}
