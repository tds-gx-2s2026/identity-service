package com.udesax.identity_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateProfileRequest(
        @NotBlank @Pattern(regexp = "^@[A-Za-z0-9_]{3,14}$") String username,
        @Size(max = 100) String displayName,
        @Size(max = 160) String bio) {
}
