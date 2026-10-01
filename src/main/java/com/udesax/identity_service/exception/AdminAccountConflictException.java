package com.udesax.identity_service.exception;

public class AdminAccountConflictException extends RuntimeException {
    public AdminAccountConflictException(String message) {
        super(message);
    }
}
