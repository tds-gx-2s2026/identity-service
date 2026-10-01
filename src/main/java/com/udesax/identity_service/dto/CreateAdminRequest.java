package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateAdminRequest(
        @NotBlank String email,
        @NotBlank String username,
        @NotBlank String displayName,
        @NotNull Role role) {
}
