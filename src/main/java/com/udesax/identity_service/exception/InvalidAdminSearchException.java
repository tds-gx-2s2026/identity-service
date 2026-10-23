package com.udesax.identity_service.exception;

public class InvalidAdminSearchException extends RuntimeException {
    public InvalidAdminSearchException() {
        super("Búsqueda de usuarios inválida");
    }
}
