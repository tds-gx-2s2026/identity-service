package com.udesax.identity_service.service;

import java.util.UUID;
import java.util.regex.Pattern;

final class ImageKeys {
    private static final Pattern KEY_PATTERN = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png)$");

    private ImageKeys() {}

    static boolean isValid(String key) {
        return key != null && KEY_PATTERN.matcher(key).matches();
    }

    static String newKey(String extension) {
        if (!"jpg".equals(extension) && !"png".equals(extension)) {
            throw new IllegalArgumentException("Extensión inválida para nueva imagen: " + extension);
        }
        return UUID.randomUUID() + "." + extension;
    }

    static String contentType(String key) {
        if (key != null && key.endsWith(".png")) {
            return "image/png";
        }
        if (key != null && key.endsWith(".jpg")) {
            return "image/jpeg";
        }
        throw new IllegalArgumentException("Clave sin extensión de imagen reconocida: " + key);
    }
}
