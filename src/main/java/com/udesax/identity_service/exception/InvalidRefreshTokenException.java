package com.udesax.identity_service.exception;

public class InvalidRefreshTokenException extends RuntimeException {
    public InvalidRefreshTokenException() {
        super("Token de refresco inválido");
    }
}
