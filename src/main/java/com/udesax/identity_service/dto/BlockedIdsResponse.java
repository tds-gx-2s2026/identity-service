package com.udesax.identity_service.dto;

import java.util.List;
import java.util.UUID;

/** Respuesta de social-service: ids bloqueados en cualquiera de las dos direcciones. */
public record BlockedIdsResponse(List<UUID> blockedIds, boolean truncated) {}
