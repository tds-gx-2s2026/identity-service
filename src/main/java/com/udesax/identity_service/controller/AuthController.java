package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.AccessValidationResponse;
import com.udesax.identity_service.dto.LoginRequest;
import com.udesax.identity_service.dto.RefreshRequest;
import com.udesax.identity_service.dto.RegisterRequest;
import com.udesax.identity_service.dto.ResendVerificationRequest;
import com.udesax.identity_service.dto.TokenResponse;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.BearerTokenExtractor;
import com.udesax.identity_service.service.TokenPair;
import com.udesax.identity_service.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final AuthService authService;

    @Value("${jwt.access-token-expiration}")
    private long accessTokenExpirationMs;

    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegisterRequest request) {
        userService.register(request.email(), request.password(), request.username(),
                request.displayName(), request.termsAccepted());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("message", "Usuario registrado; revisá tu email para validar la cuenta"));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Map<String, String>> verifyEmail(@RequestParam String token) {
        userService.verifyEmail(token);
        return ResponseEntity.ok(Map.of("message", "Email verificado correctamente"));
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<Map<String, String>> resendVerification(
            @Valid @RequestBody ResendVerificationRequest request) {
        userService.resendVerification(request.email());
        return ResponseEntity.ok(Map.of("message", "Si la cuenta existe, se envió un nuevo token"));
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        TokenPair pair = authService.login(request.identifier(), request.password());
        return toResponse(pair);
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        TokenPair pair = authService.refresh(request.refreshToken());
        return toResponse(pair);
    }

    @PostMapping("/validate")
    public ResponseEntity<AccessValidationResponse> validate(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        AuthenticatedSession session = authService.validate(BearerTokenExtractor.extract(authorization));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(AccessValidationResponse.from(session));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        authService.logout(BearerTokenExtractor.extract(authorization));
        return ResponseEntity.noContent().build();
    }

    private TokenResponse toResponse(TokenPair pair) {
        return new TokenResponse(
                pair.accessToken(),
                pair.refreshToken(),
                "Bearer",
                accessTokenExpirationMs / 1000);
    }
}
