package com.udesax.identity_service.support;

import com.udesax.identity_service.dto.MediaUrls;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Fija el prefijo público de media en su default antes y después de cada test.
 *
 * <p>{@code MediaUrls} guarda el prefijo en un estático global de la JVM: cualquier
 * contexto de Spring que arranque durante la suite construye {@code MediaUrlsConfig}
 * y lo sobrescribe con lo que traiga el entorno ({@code MEDIA_PUBLIC_PREFIX} de
 * {@code .env} o del SO). Además Spring cachea contextos, así que fijar la propiedad
 * sólo alcanza en la creación del contexto, no en cada test. Sin esta extensión, las
 * aserciones sobre {@code /media/...} dependerían del entorno del desarrollador y del
 * orden de ejecución.
 */
public class PrefijoDeMediaPorDefecto implements BeforeEachCallback, AfterEachCallback {

    @Override
    public void beforeEach(ExtensionContext context) {
        MediaUrls.configure(MediaUrls.DEFAULT_PUBLIC_PREFIX);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        MediaUrls.configure(MediaUrls.DEFAULT_PUBLIC_PREFIX);
    }
}
