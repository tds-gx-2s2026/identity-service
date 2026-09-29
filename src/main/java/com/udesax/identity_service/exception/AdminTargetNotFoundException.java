package com.udesax.identity_service.exception;

public class AdminTargetNotFoundException extends RuntimeException {
    public AdminTargetNotFoundException() {
        super("No se encontró el usuario");
    }
}
