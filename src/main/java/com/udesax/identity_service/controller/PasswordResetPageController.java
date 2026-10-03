package com.udesax.identity_service.controller;

import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.NewPasswordSameAsCurrentException;
import com.udesax.identity_service.exception.PasswordConfirmationMismatchException;
import com.udesax.identity_service.exception.PasswordResetTokenExpiredException;
import com.udesax.identity_service.exception.PasswordResetTokenNotFoundException;
import com.udesax.identity_service.service.PasswordResetService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// Reseteo de contraseña desde el navegador (#234): el link https del mail abre
// el formulario, que vuelve por POST form-urlencoded. El POST JSON de mobile
// sigue en PasswordResetController; las reglas (#10) viven en PasswordResetService.
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class PasswordResetPageController {

    private static final String HTML_UTF8 = "text/html;charset=UTF-8";

    // El token viaja en la URL: la página no se cachea, no se puede embeber
    // (clickjacking) y no carga nada externo ni manda el formulario a otro origen.
    private static final String CONTENT_SECURITY_POLICY = "default-src 'none'; style-src 'unsafe-inline'; "
            + "form-action 'self'; frame-ancestors 'none'; base-uri 'none'";

    private final PasswordResetService passwordResetService;

    @GetMapping(value = "/reset-password", produces = HTML_UTF8)
    public ResponseEntity<String> resetPasswordPage(@RequestParam(name = "token", required = false) String token) {
        if (token == null || token.isBlank()) {
            return htmlResponse(HttpStatus.BAD_REQUEST, PasswordResetHtml.MISSING_TOKEN_HTML);
        }
        try {
            passwordResetService.validateResetToken(token);
            return htmlResponse(HttpStatus.OK, PasswordResetHtml.form(token, null));
        } catch (RuntimeException e) {
            return errorPage(e);
        }
    }

    // Sin `produces`: la respuesta siempre es HTML y no debe depender del Accept.
    @PostMapping(value = "/reset-password", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> resetPasswordFromForm(
            @RequestParam(name = "token", required = false) String token,
            @RequestParam(name = "newPassword", required = false) String newPassword,
            @RequestParam(name = "confirmNewPassword", required = false) String confirmNewPassword) {
        if (token == null || token.isBlank()) {
            return htmlResponse(HttpStatus.BAD_REQUEST, PasswordResetHtml.MISSING_TOKEN_HTML);
        }
        if (isBlank(newPassword) || isBlank(confirmNewPassword)) {
            return formWithError(token, "Completá la nueva contraseña y su confirmación");
        }
        // Doble confirmación (#10): mismo criterio que la validación del DTO JSON.
        if (!newPassword.equals(confirmNewPassword)) {
            return formWithError(token, new PasswordConfirmationMismatchException().getMessage());
        }
        try {
            passwordResetService.resetPassword(token, newPassword);
            return htmlResponse(HttpStatus.OK, PasswordResetHtml.SUCCESS_HTML);
        } catch (InvalidPasswordException | NewPasswordSameAsCurrentException e) {
            return formWithError(token, e.getMessage());
        } catch (RuntimeException e) {
            return errorPage(e);
        }
    }

    // Token vencido/usado/inválido o base caída: página de error sin el formulario.
    // Cualquier otra excepción se propaga como hasta ahora (GlobalExceptionHandler).
    private ResponseEntity<String> errorPage(RuntimeException e) {
        if (e instanceof PasswordResetTokenNotFoundException) {
            return htmlResponse(HttpStatus.BAD_REQUEST, PasswordResetHtml.INVALID_OR_USED_TOKEN_HTML);
        }
        if (e instanceof PasswordResetTokenExpiredException) {
            return htmlResponse(HttpStatus.BAD_REQUEST, PasswordResetHtml.EXPIRED_TOKEN_HTML);
        }
        if (e instanceof DataAccessException || e instanceof TransactionException) {
            return htmlResponse(HttpStatus.SERVICE_UNAVAILABLE, PasswordResetHtml.SERVICE_UNAVAILABLE_HTML);
        }
        throw e;
    }

    private ResponseEntity<String> formWithError(String token, String message) {
        return htmlResponse(HttpStatus.BAD_REQUEST, PasswordResetHtml.form(token, message));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private ResponseEntity<String> htmlResponse(HttpStatus status, String htmlBody) {
        return ResponseEntity.status(status)
                .contentType(MediaType.parseMediaType(HTML_UTF8))
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
                .body(htmlBody);
    }
}
