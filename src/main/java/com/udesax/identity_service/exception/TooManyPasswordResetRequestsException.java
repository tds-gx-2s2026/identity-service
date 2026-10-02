package com.udesax.identity_service.exception;

public class TooManyPasswordResetRequestsException extends RuntimeException {
    public TooManyPasswordResetRequestsException(String email) {
        super("Se alcanzó el límite de pedidos de recuperación de contraseña para: " + email);
    }
}
