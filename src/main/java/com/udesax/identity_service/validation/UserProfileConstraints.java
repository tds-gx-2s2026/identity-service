package com.udesax.identity_service.validation;

public final class UserProfileConstraints {

    public static final String USERNAME_PATTERN = "^@[A-Za-z0-9_]{3,14}$";
    public static final int BIO_MAX_LENGTH = 160;

    private UserProfileConstraints() {
    }
}
