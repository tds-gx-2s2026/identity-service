package com.udesax.identity_service.service;

import java.util.UUID;

public record RefreshTokenContext(UUID userId, UUID sessionId) {
}
