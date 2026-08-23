package com.udesax.identity_service.exception;

public class PasswordConfirmationMismatchException extends RuntimeException {
    public PasswordConfirmationMismatchException() {
        super("La confirmación de la nueva contraseña no coincide");
    }
}
