package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.InvalidPasswordException;

import java.util.regex.Pattern;

public final class PasswordPolicy {

    private static final Pattern PASSWORD_PATTERN = Pattern.compile("^(?=.*[A-Z])(?=.*\\d).{8,}$");

    private PasswordPolicy() {
    }

    public static void validate(String rawPassword) {
        if (rawPassword == null || !PASSWORD_PATTERN.matcher(rawPassword).matches()) {
            throw new InvalidPasswordException();
        }
    }
}