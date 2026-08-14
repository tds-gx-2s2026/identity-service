package com.udesax.identity_service.dto;

import com.udesax.identity_service.validation.UserProfileConstraints;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record RegisterRequest(
        @NotBlank @Email String email,
        @NotBlank @Pattern(regexp = "^(?=.*[A-Z])(?=.*\\d).{8,}$") String password,
        @NotBlank @Pattern(regexp = UserProfileConstraints.USERNAME_PATTERN) String username,
        @NotBlank String displayName,
        @AssertTrue boolean termsAccepted) {
}
