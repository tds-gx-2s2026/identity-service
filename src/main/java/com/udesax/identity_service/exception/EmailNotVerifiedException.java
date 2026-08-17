package com.udesax.identity_service.exception;

public class EmailNotVerifiedException extends RuntimeException {
    public EmailNotVerifiedException() {
        super("Revisá tu casilla de correo para validar tu cuenta.");
    }
}
