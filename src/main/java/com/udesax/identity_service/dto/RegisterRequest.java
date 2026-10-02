package com.udesax.identity_service.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record RegisterRequest(
        @NotBlank @Email String email,

        @NotBlank @Pattern(regexp = "^(?=.*[A-Z])(?=.*\\d).{8,}$")
        String password,

        @NotBlank @Pattern(regexp = "^@[A-Za-z0-9_]{3,14}$") String username,
        @NotBlank String displayName,
        @AssertTrue boolean termsAccepted) {}
