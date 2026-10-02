package com.udesax.identity_service.exception;

public class PasswordResetTokenExpiredException extends RuntimeException {
    public PasswordResetTokenExpiredException() {
        super("El token de recuperación de contraseña expiró");
    }
}
