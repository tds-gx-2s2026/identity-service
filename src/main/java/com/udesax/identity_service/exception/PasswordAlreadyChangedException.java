package com.udesax.identity_service.exception;

public class PasswordAlreadyChangedException extends RuntimeException {
    public PasswordAlreadyChangedException() {
        super("La contraseña ya fue cambiada. Ingresá normalmente.");
    }
}
