package com.udesax.identity_service.service;

import java.util.Locale;

/**
 * Normalización de identificadores de usuario (email y username) para autenticación
 * y recuperación de contraseña.
 */
public final class UserIdentifier {

    private UserIdentifier() {}

    public static String normalizeEmail(String identifier) {
        if (identifier == null) {
            return null;
        }
        return identifier.toLowerCase(Locale.ROOT);
    }

    public static String normalizeUsername(String identifier) {
        if (identifier == null) {
            return null;
        }
        String normalized = identifier.toLowerCase(Locale.ROOT);
        return normalized.startsWith("@") ? normalized : "@" + normalized;
    }
}
