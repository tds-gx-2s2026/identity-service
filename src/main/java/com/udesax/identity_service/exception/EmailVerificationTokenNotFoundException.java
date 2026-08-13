package com.udesax.identity_service.exception;

public class EmailVerificationTokenNotFoundException extends RuntimeException {
    public EmailVerificationTokenNotFoundException() {
        super("El token de verificación no es válido");
    }
}
