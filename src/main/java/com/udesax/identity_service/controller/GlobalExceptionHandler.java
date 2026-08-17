package com.udesax.identity_service.controller;

import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst().map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("Datos de registro inválidos");
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<Map<String, String>> handleInvalidCredentials(InvalidCredentialsException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Credenciales inválidas"));
    }

    @ExceptionHandler(AccountLockedException.class)
    ResponseEntity<Map<String, String>> handleAccountLocked(AccountLockedException exception) {
        long minutes = Math.max(1, Duration.between(Instant.now(), exception.getLockedUntil()).toMinutes() + 1);
        return ResponseEntity.status(HttpStatus.LOCKED)
                .body(Map.of("error", "Cuenta bloqueada temporalmente. Reintentá en " + minutes + " minutos."));
    }

    @ExceptionHandler(AccountSuspendedException.class)
    ResponseEntity<Map<String, String>> handleAccountSuspended(AccountSuspendedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "Cuenta suspendida"));
    }

    @ExceptionHandler(EmailNotVerifiedException.class)
    ResponseEntity<Map<String, String>> handleEmailNotVerified(EmailNotVerifiedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "Revisá tu casilla de correo para validar tu cuenta."));
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    ResponseEntity<Map<String, String>> handleInvalidRefreshToken(InvalidRefreshTokenException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Token de refresco inválido"));
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<Map<String, String>> handleBusinessError(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", exception.getMessage()));
    }
}
