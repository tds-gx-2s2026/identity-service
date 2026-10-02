package com.udesax.identity_service.exception;

public class PasswordResetTokenNotFoundException extends RuntimeException {
    public PasswordResetTokenNotFoundException() {
        super("El token de recuperación de contraseña no es válido");
    }
}
