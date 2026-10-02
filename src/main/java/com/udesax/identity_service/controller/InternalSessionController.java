package com.udesax.identity_service.controller;

import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.service.AccessTokenIdentity;
import com.udesax.identity_service.service.AccessTokenValidationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service-authenticated state lookup; the gateway must verify the JWT first. */
@RestController
@RequestMapping("/internal/auth")
@RequiredArgsConstructor
public class InternalSessionController {
    private final AccessTokenValidationService validation;

    public record StateRequest(@NotNull UUID sub, @NotNull UUID sid) {}

    @PostMapping("/session-state")
    public ResponseEntity<Map<String, Object>> state(@Valid @RequestBody StateRequest request) {
        Map<String, Object> result;
        try {
            var session = validation.validateState(new AccessTokenIdentity(request.sub(), request.sid()));
            result = Map.of(
                    "active",
                    true,
                    "sub",
                    session.sub(),
                    "sid",
                    session.sid(),
                    "role",
                    session.role().name());
        } catch (InvalidAccessTokenException invalid) {
            // 401 is reserved for invalid service credentials, never ambiguous with user state.
            result = Map.of("active", false);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
