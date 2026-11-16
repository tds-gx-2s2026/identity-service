package com.udesax.identity_service.feedback;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record FeedbackRequest(
        @NotBlank @Size(max = 500) String content,
        @NotBlank @Pattern(regexp = "ios|android") String platform,

        @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._+\\-]{0,31}")
        String appVersion) {}
