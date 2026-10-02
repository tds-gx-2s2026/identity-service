package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.AccessValidationResponse;
import com.udesax.identity_service.dto.ChangeTemporaryPasswordRequest;
import com.udesax.identity_service.dto.LoginRequest;
import com.udesax.identity_service.dto.RefreshRequest;
import com.udesax.identity_service.dto.RegisterRequest;
import com.udesax.identity_service.dto.ResendVerificationRequest;
import com.udesax.identity_service.dto.TokenResponse;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.BearerTokenExtractor;
import com.udesax.identity_service.service.TokenPair;
import com.udesax.identity_service.service.UserService;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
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
            <title>Email verificado</title>
            <style>
              * { box-sizing: border-box; }
              body {
                margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
                padding: 28px; background: #F5F7FB; color: #101828;
                font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
              }
              main {
                width: 100%; max-width: 420px; padding: 36px 28px; background: #FFFFFF;
                border: 1px solid #E4E7EC; border-radius: 16px; text-align: center;
              }
              .icon {
                width: 64px; height: 64px; margin: 0 auto 22px; border-radius: 50%;
                background: #2457D6; display: flex; align-items: center; justify-content: center;
              }
              h1 { margin: 0 0 12px; font-size: 28px; font-weight: 800; line-height: 1.2; }
              p { margin: 0; color: #475467; font-size: 17px; line-height: 26px; }
            </style></head>
            <body><main>
            <div class="icon" aria-hidden="true"><svg width="32" height="32" viewBox="0 0 24 24" fill="none" \
            stroke="#FFFFFF" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">\
            <polyline points="20 6 9 17 4 12"/></svg></div>
            <h1>Email verificado correctamente</h1>
            <p>Ya podés volver a la aplicación e iniciar sesión.</p>
            </main></body>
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
    public ResponseEntity<String> verifyEmailFromBrowser(@RequestParam(name = "token", required = false) String token) {
        if (token == null || token.isBlank()) {
            return htmlResponse(HttpStatus.BAD_REQUEST, VerificationEmailErrorHtml.MISSING_TOKEN_HTML);
        }
        try {
            userService.verifyEmail(token);
            return htmlResponse(HttpStatus.OK, EMAIL_VERIFIED_HTML);
        } catch (EmailVerificationTokenNotFoundException e) {
            return htmlResponse(HttpStatus.BAD_REQUEST, VerificationEmailErrorHtml.INVALID_OR_USED_TOKEN_HTML);
        } catch (EmailVerificationTokenExpiredException e) {
            return htmlResponse(HttpStatus.BAD_REQUEST, VerificationEmailErrorHtml.EXPIRED_TOKEN_HTML);
        } catch (DataAccessException | TransactionException e) {
            return htmlResponse(HttpStatus.SERVICE_UNAVAILABLE, VerificationEmailErrorHtml.SERVICE_UNAVAILABLE_HTML);
        }
    }

    private ResponseEntity<String> htmlResponse(HttpStatus status, String htmlBody) {
        return ResponseEntity.status(status)
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .body(htmlBody);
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
