package com.udesax.identity_service.exception;

public class UserNotFoundException extends RuntimeException {
    public UserNotFoundException() {
        super("No se encontró el usuario");
    }
}
