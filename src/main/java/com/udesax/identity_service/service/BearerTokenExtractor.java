package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.InvalidAccessTokenException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BearerTokenExtractor {

    private static final Pattern BEARER = Pattern.compile("^Bearer[\\t ]+(\\S+)$", Pattern.CASE_INSENSITIVE);

    private BearerTokenExtractor() {
    }

    public static String extract(String authorization) {
        if (authorization == null) {
            throw new InvalidAccessTokenException();
        }
        Matcher matcher = BEARER.matcher(authorization);
        if (!matcher.matches()) {
            throw new InvalidAccessTokenException();
        }
        return matcher.group(1);
    }
}
