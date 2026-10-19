package com.udesax.identity_service.exception;

public class AccountUnderReviewException extends RuntimeException {
    public AccountUnderReviewException() {
        super("Cuenta en revisión");
    }
}
