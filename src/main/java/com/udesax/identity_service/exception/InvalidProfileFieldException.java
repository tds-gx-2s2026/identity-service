package com.udesax.identity_service.exception;

public class InvalidProfileFieldException extends RuntimeException {

    public InvalidProfileFieldException(String field, String reason) {
        super("El campo " + field + " " + reason);
    }
}
