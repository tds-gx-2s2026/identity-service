package com.udesax.identity_service.exception;

public class EmailVerificationTokenExpiredException extends RuntimeException {
    public EmailVerificationTokenExpiredException() {
        super("El token de verificación expiró; solicitá uno nuevo");
    }
}
