package com.udesax.identity_service.exception;

public class TemporaryPasswordExpiredException extends RuntimeException {
    public TemporaryPasswordExpiredException() {
        super("La contraseña temporal venció. Pedile una nueva a un SuperAdmin.");
    }
}
