package com.udesax.identity_service.dto;

import jakarta.validation.constraints.NotNull;

public record UpdatePrivacyRequest(@NotNull Boolean isPrivate) {
}
