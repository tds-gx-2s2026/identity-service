package com.udesax.identity_service.exception;

public class InvalidAccessTokenException extends RuntimeException {

    public InvalidAccessTokenException() {
        super("Token de acceso inválido");
    }
}
