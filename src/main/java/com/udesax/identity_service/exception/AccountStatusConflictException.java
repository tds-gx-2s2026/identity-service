package com.udesax.identity_service.exception;

public class AccountStatusConflictException extends RuntimeException {
    public AccountStatusConflictException(String message) {
        super(message);
    }
}
