package com.udesax.identity_service.dto;

import com.udesax.identity_service.validation.PlainTextSize;
import com.udesax.identity_service.validation.UserProfileConstraints;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateProfileRequest(
        @NotBlank
        @Pattern(regexp = UserProfileConstraints.USERNAME_PATTERN)
        String username,
        String displayName,
        @PlainTextSize(max = UserProfileConstraints.BIO_MAX_LENGTH)
        String bio) {
}
