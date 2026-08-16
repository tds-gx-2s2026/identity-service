package com.udesax.identity_service.web;

import com.udesax.identity_service.exception.AccountLockedException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.EmailNotVerifiedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidRefreshTokenException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Duration;
import java.time.Instant;

@RestControllerAdvice
public class GlobalExceptionHandler {

    public record ErrorResponse(String message) {
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ErrorResponse handleInvalidCredentials(InvalidCredentialsException ex) {
        return new ErrorResponse("Credenciales inválidas");
    }

    @ExceptionHandler(AccountLockedException.class)
    @ResponseStatus(HttpStatus.LOCKED)
    public ErrorResponse handleAccountLocked(AccountLockedException ex) {
        long minutes = Math.max(1, Duration.between(Instant.now(), ex.getLockedUntil()).toMinutes() + 1);
        return new ErrorResponse("Cuenta bloqueada temporalmente. Reintentá en " + minutes + " minutos.");
    }

    @ExceptionHandler(AccountSuspendedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleAccountSuspended(AccountSuspendedException ex) {
        return new ErrorResponse("Cuenta suspendida");
    }

    @ExceptionHandler(EmailNotVerifiedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleEmailNotVerified(EmailNotVerifiedException ex) {
        return new ErrorResponse("Revisá tu casilla de correo para validar tu cuenta.");
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ErrorResponse handleInvalidRefreshToken(InvalidRefreshTokenException ex) {
        return new ErrorResponse("Token de refresco inválido");
    }
}
