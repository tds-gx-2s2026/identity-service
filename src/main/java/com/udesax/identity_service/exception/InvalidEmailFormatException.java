package com.udesax.identity_service.exception;

public class InvalidEmailFormatException extends RuntimeException {

    public InvalidEmailFormatException(String email) {
        super("El formato del email no es válido: " + email);
    }
}
