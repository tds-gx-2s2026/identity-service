package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.AccessValidationResponse;
import com.udesax.identity_service.dto.ChangeTemporaryPasswordRequest;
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
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final String EMAIL_VERIFIED_HTML = """
            <!doctype html>
            <html lang="es">
            <head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Email verificado</title></head>
            <body><main><h1>Email verificado correctamente</h1>
            <p>Ya podés volver a la aplicación e iniciar sesión.</p></main></body>
            </html>
            """;

    private final UserService userService;
    private final AuthService authService;

    @Value("${jwt.access-token-expiration}")
    private long accessTokenExpirationMs;

    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegisterRequest request) {
        userService.register(
                request.email(),
                request.password(),
                request.username(),
                request.displayName(),
                request.termsAccepted());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("message", "Usuario registrado; revisá tu email para validar la cuenta"));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Map<String, String>> verifyEmail(@RequestParam String token) {
        userService.verifyEmail(token);
        return ResponseEntity.ok(Map.of("message", "Email verificado correctamente"));
    }

    @GetMapping(value = "/verify-email", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> verifyEmailFromBrowser(@RequestParam String token) {
        userService.verifyEmail(token);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .body(EMAIL_VERIFIED_HTML);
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

    @PostMapping("/admin/login")
    public TokenResponse adminLogin(@Valid @RequestBody LoginRequest request) {
        TokenPair pair = authService.adminLogin(request.identifier(), request.password());
        return toResponse(pair);
    }

    @PostMapping("/admin/first-password")
    public TokenResponse changeTemporaryPassword(@Valid @RequestBody ChangeTemporaryPasswordRequest request) {
        TokenPair pair = authService.changeTemporaryPassword(
                request.identifier(), request.temporaryPassword(), request.newPassword(), request.confirmNewPassword());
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
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(AccessValidationResponse.from(session));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        authService.logout(BearerTokenExtractor.extract(authorization));
        return ResponseEntity.noContent().build();
    }

    private TokenResponse toResponse(TokenPair pair) {
        return new TokenResponse(pair.accessToken(), pair.refreshToken(), "Bearer", accessTokenExpirationMs / 1000);
    }
}
