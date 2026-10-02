package com.udesax.identity_service.config;

import com.udesax.identity_service.dto.MediaUrls;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * Aplica el prefijo público de media al arrancar. Un valor inválido impide iniciar
 * el servicio en lugar de emitir URLs rotas.
 */
@Configuration
public class MediaUrlsConfig {

    public MediaUrlsConfig(
            @Value("${app.media.public-prefix:" + MediaUrls.DEFAULT_PUBLIC_PREFIX + "}") String publicPrefix) {
        MediaUrls.configure(publicPrefix);
    }
}
