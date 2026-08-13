package com.udesax.identity_service.exception;

public class InvalidHandleFormatException extends RuntimeException {
    public InvalidHandleFormatException(String handle) {
        super("El formato del handle no es válido: " + handle);
    }
}