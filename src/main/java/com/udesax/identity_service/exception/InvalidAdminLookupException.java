package com.udesax.identity_service.exception;

public class InvalidAdminLookupException extends RuntimeException {
    public InvalidAdminLookupException() {
        super("Ingresá un email, handle o ID");
    }
}
