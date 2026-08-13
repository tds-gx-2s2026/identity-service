package com.udesax.identity_service.exception;

public class InvalidRegistrationFieldException extends RuntimeException {
    public InvalidRegistrationFieldException(String field) {
        super("El campo obligatorio no puede estar vacío: " + field);
    }
}
