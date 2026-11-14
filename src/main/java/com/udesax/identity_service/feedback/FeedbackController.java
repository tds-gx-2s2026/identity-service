package com.udesax.identity_service.feedback;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/users/me/feedback")
public class FeedbackController {
    private final FeedbackService service;

    public record Receipt(UUID id, Instant createdAt) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Receipt submit(@Valid @RequestBody FeedbackRequest request, Authentication authentication) {
        var result = service.submit((UUID) authentication.getPrincipal(), request);
        return new Receipt(result.getId(), result.getCreatedAt());
    }
}
