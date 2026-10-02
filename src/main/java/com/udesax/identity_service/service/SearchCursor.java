package com.udesax.identity_service.service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Opaque offset cursor. The MVP paginates by offset (ranked results make keyset awkward). */
public final class SearchCursor {
    /**
     * Upper bound on the paginable offset. Caps deep-scroll: OFFSET N forces
     * Postgres to generate and discard N ranked rows, so an unbounded
     * client-supplied offset is a cheap amplification vector.
     */
    public static final int MAX_OFFSET = 10_000;

    private SearchCursor() {}

    public static String encode(int nextOffset) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(("o:" + nextOffset).getBytes(StandardCharsets.UTF_8));
    }

    public static int decodeOffset(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!decoded.startsWith("o:")) {
                throw new IllegalArgumentException("bad prefix");
            }
            int offset = Integer.parseInt(decoded.substring(2));
            if (offset < 0 || offset > MAX_OFFSET) {
                throw new IllegalArgumentException("offset out of range");
            }
            return offset;
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cursor de búsqueda inválido");
        }
    }
}
