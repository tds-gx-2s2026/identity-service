package com.udesax.identity_service.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class SearchQuery {
    public static final int MAX_QUERY_LEN = 50;

    private SearchQuery() {}

    /** Lowercases, trims, and strips one leading '@' (handles are stored as '@ana'). */
    public static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.startsWith("@")) {
            value = value.substring(1);
        }
        // Re-trim: stripping '@' can expose leading whitespace (e.g. "@ ana").
        value = value.trim().toLowerCase();
        if (value.isEmpty() || value.length() > MAX_QUERY_LEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Búsqueda inválida");
        }
        return value;
    }

    /** Escapes LIKE metacharacters so user input matches literally under ESCAPE '\'. */
    public static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
