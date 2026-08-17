package com.udesax.identity_service.exception;

public class AccountSuspendedException extends RuntimeException {
    public AccountSuspendedException() {
        super("Cuenta suspendida");
    }
}
