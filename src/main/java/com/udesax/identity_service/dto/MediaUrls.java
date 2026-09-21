package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;

/**
 * Construye las URLs públicas de media que Identity emite en sus respuestas.
 *
 * <p>El prefijo es configurable por entorno ({@code MEDIA_PUBLIC_PREFIX}); lo carga
 * {@code MediaUrlsConfig} al arrancar. Sin configuración se emite {@code /media/...},
 * que es la ruta que Identity sirve directamente. Contrato: spec #191 de udesa-x.
 */
public final class MediaUrls {

    public static final String DEFAULT_PUBLIC_PREFIX = "/media";
    private static final String DEFAULT_AVATAR_FILE = "default-avatar.svg";

    private static volatile String publicPrefix = DEFAULT_PUBLIC_PREFIX;

    private MediaUrls() {
    }

    public static void configure(String prefix) {
        publicPrefix = validPrefix(prefix);
    }

    public static String avatar(User user) {
        return user.getAvatarKey() == null ? defaultAvatar() : media(user.getAvatarKey());
    }

    public static String defaultAvatar() {
        return media(DEFAULT_AVATAR_FILE);
    }

    public static String media(String key) {
        return key == null ? null : publicPrefix + "/" + key;
    }

    // Se valida el prefijo ya normalizado: "/" o "http://" quedarían vacíos o sin host.
    private static String validPrefix(String prefix) {
        String normalized = prefix == null ? "" : prefix.replaceAll("/+$", "");
        boolean rootRelative = normalized.startsWith("/") && !normalized.startsWith("//");
        boolean absolute = normalized.startsWith("http://") || normalized.startsWith("https://");
        if (!rootRelative && !absolute) {
            throw new IllegalArgumentException(
                    "MEDIA_PUBLIC_PREFIX debe empezar con '/' o con 'http(s)://', recibido: '" + prefix + "'");
        }
        return normalized;
    }
}
