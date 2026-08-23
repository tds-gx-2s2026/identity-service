package com.udesax.identity_service.service;

import java.util.UUID;

public record AccessTokenIdentity(UUID sub, UUID sid) {
}
