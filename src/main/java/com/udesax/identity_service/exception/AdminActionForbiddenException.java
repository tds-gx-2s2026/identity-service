package com.udesax.identity_service.exception;

public class AdminActionForbiddenException extends RuntimeException {
    public AdminActionForbiddenException(String message) {
        super(message);
    }
}
