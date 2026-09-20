package com.udesax.identity_service.exception;

public class AdminAccessRequiredException extends RuntimeException {
    public AdminAccessRequiredException() {
        super("Se requiere rol administrativo");
    }
}
