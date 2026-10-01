package com.udesax.identity_service.dto;

import jakarta.validation.constraints.NotBlank;

public record ChangeTemporaryPasswordRequest(
        @NotBlank String identifier,
        @NotBlank String temporaryPassword,
        @NotBlank String newPassword,
        @NotBlank String confirmNewPassword) {
}
