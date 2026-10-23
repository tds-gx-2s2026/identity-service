package com.udesax.identity_service.controller;

import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountStatusConflictException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.AccountUnderReviewException;
import com.udesax.identity_service.exception.AdminAccessRequiredException;
import com.udesax.identity_service.exception.AdminAccountConflictException;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.exception.AdminTargetNotFoundException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.ImageKeyCollisionException;
import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.exception.ImageStorageUnavailableException;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import com.udesax.identity_service.exception.PasswordAlreadyChangedException;
import com.udesax.identity_service.exception.PasswordChangeRequiredException;
import com.udesax.identity_service.exception.TemporaryPasswordExpiredException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("Datos de registro inválidos");
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<Map<String, String>> handleInvalidCredentials(InvalidCredentialsException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Credenciales inválidas"));
    }

    @ExceptionHandler(AccountLockedException.class)
    ResponseEntity<Map<String, Object>> handleAccountLocked(AccountLockedException exception) {
        long minutes = Math.max(
                1, Duration.between(Instant.now(), exception.getLockedUntil()).toMinutes() + 1);
        return ResponseEntity.status(HttpStatus.LOCKED)
                .body(Map.of(
                        "error",
                        "Cuenta bloqueada temporalmente. Reintentá en " + minutes + " minutos.",
                        // instante exacto en ISO-8601, para que un cliente (ej. el
                        // formulario del backoffice) pueda rehabilitarse solo sin
                        // depender de "minutos" redondeados.
                        "lockedUntil",
                        exception.getLockedUntil().toString()));
    }

    @ExceptionHandler(AdminAccessRequiredException.class)
    ResponseEntity<Map<String, String>> handleAdminAccessRequired(AdminAccessRequiredException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "Acceso restringido a administradores"));
    }

    @ExceptionHandler(AdminActionForbiddenException.class)
    ResponseEntity<Map<String, String>> handleAdminActionForbidden(AdminActionForbiddenException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", exception.getMessage()));
    }

    // 404 solo en rutas administrativas: UserNotFoundException sigue cayendo en
    // el 400 generico para no habilitar enumeracion en los endpoints publicos.
    @ExceptionHandler(AdminTargetNotFoundException.class)
    ResponseEntity<Map<String, String>> handleAdminTargetNotFound(AdminTargetNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountStatusConflictException.class)
    ResponseEntity<Map<String, String>> handleAccountStatusConflict(AccountStatusConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountSuspendedException.class)
    ResponseEntity<Map<String, String>> handleAccountSuspended(AccountSuspendedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Cuenta suspendida"));
    }

    @ExceptionHandler(AccountUnderReviewException.class)
    ResponseEntity<Map<String, String>> handleAccountUnderReview(AccountUnderReviewException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("code", "ACCOUNT_UNDER_REVIEW", "error", "Tu cuenta está en revisión"));
    }

    @ExceptionHandler(EmailNotVerifiedException.class)
    ResponseEntity<Map<String, String>> handleEmailNotVerified(EmailNotVerifiedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of(
                        "code", "EMAIL_NOT_VERIFIED",
                        "error", "Revisá tu casilla de correo para validar tu cuenta."));
    }

    // 403 con code, como EMAIL_NOT_VERIFIED: el cliente distingue "cambiá la
    // temporal" y "venció" del 403 de rol sin parsear el mensaje (#50).
    @ExceptionHandler(PasswordChangeRequiredException.class)
    ResponseEntity<Map<String, String>> handlePasswordChangeRequired(PasswordChangeRequiredException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("code", "PASSWORD_CHANGE_REQUIRED", "error", exception.getMessage()));
    }

    @ExceptionHandler(TemporaryPasswordExpiredException.class)
    ResponseEntity<Map<String, String>> handleTemporaryPasswordExpired(TemporaryPasswordExpiredException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("code", "TEMPORARY_PASSWORD_EXPIRED", "error", exception.getMessage()));
    }

    @ExceptionHandler({AdminAccountConflictException.class, PasswordAlreadyChangedException.class})
    ResponseEntity<Map<String, String>> handleAdminAccountConflict(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    ResponseEntity<Map<String, String>> handleInvalidRefreshToken(InvalidRefreshTokenException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Token de refresco inválido"));
    }

    @ExceptionHandler(InvalidAccessTokenException.class)
    ResponseEntity<Map<String, String>> handleInvalidAccessToken(InvalidAccessTokenException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Token de acceso inválido"));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<Map<String, String>> handlePersistenceUnavailable(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "Servicio de identidad no disponible"));
    }

    @ExceptionHandler(ImageNotFoundException.class)
    ResponseEntity<Map<String, String>> handleImageNotFound(ImageNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Imagen no encontrada"));
    }

    @ExceptionHandler({ImageStorageUnavailableException.class, ImageKeyCollisionException.class})
    ResponseEntity<Map<String, String>> handleImageStorageUnavailable(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "Almacenamiento de imágenes no disponible"));
    }

    // ResponseStatusException extends RuntimeException: sin este handler mas
    // especifico, el catch-all de abajo lo capturaba primero y aplanaba
    // cualquier status (por ejemplo el 503 de fail-closed ante social caido)
    // a 400, ocultando al cliente que el problema es una dependencia caida y
    // no un pedido malformado. Spring despacha al handler mas especifico, asi
    // que este toma precedencia sin importar el orden de declaracion.
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> handleResponseStatus(ResponseStatusException exception) {
        // getReason() es nullable (el constructor de un solo argumento no lo
        // pide) y Map.of tira NPE ante un valor nulo, lo que convertiria un
        // 404 limpio en un 500 nacido dentro del propio handler. Hoy los tres
        // puntos que tiran ResponseStatusException pasan un reason explicito,
        // asi que el fallback es defensivo, no camino real.
        return ResponseEntity.status(exception.getStatusCode())
                .body(Map.of("error", Objects.requireNonNullElse(exception.getReason(), "Error en la solicitud")));
    }

    // Un query param o path variable que no se puede convertir (page=abc, un id que
    // no es UUID): sin este handler caeria en el generico y devolveria el mensaje
    // crudo de Spring, con nombres de clases de Java.
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Map<String, String>> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "Parámetro inválido: " + exception.getName()));
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<Map<String, String>> handleBusinessError(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", exception.getMessage()));
    }
}
