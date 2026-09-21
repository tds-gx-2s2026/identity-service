package com.udesax.identity_service.config;

import com.udesax.identity_service.dto.MediaUrls;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;

import static org.assertj.core.api.Assertions.assertThat;

class MediaUrlsConfigTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(MediaUrlsConfig.class);

    /**
     * Mismo camino que el arranque real: MediaUrlsConfig se detecta por escaneo de
     * componentes y app.media.public-prefix sale de application.properties, que lo toma
     * de MEDIA_PUBLIC_PREFIX. No levanta el resto del contexto (base de datos, seguridad).
     */
    private final ApplicationContextRunner arranqueReal = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(EscaneoDeMediaUrlsConfig.class);

    @Configuration
    @ComponentScan(basePackageClasses = MediaUrlsConfig.class, excludeFilters = @ComponentScan.Filter(
            type = FilterType.REGEX, pattern = ".*\\.config\\.(?!MediaUrlsConfig$).*"))
    static class EscaneoDeMediaUrlsConfig {
    }

    @AfterEach
    void restaurarPrefijoPorDefecto() {
        MediaUrls.configure(MediaUrls.DEFAULT_PUBLIC_PREFIX);
    }

    @Test
    void elArranqueRealTomaMediaPublicPrefixDesdeApplicationProperties() {
        arranqueReal
                .withPropertyValues("MEDIA_PUBLIC_PREFIX=/api/identity/media")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(MediaUrlsConfig.class);
                    assertThat(MediaUrls.media("k.png")).isEqualTo("/api/identity/media/k.png");
                });
    }

    @Test
    void elArranqueRealFallaConUnMediaPublicPrefixInvalido() {
        arranqueReal
                .withPropertyValues("MEDIA_PUBLIC_PREFIX=api/identity/media")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("MEDIA_PUBLIC_PREFIX"));
    }

    @Test
    void sinPropiedadUsaElPrefijoActual() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(MediaUrls.media("k.png")).isEqualTo("/media/k.png");
        });
    }

    @Test
    void aplicaElPrefijoConfiguradoAlArrancar() {
        contextRunner
                .withPropertyValues("app.media.public-prefix=/api/identity/media")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(MediaUrls.media("k.png")).isEqualTo("/api/identity/media/k.png");
                    assertThat(MediaUrls.defaultAvatar())
                            .isEqualTo("/api/identity/media/default-avatar.svg");
                });
    }

    @Test
    void unPrefijoInvalidoImpideArrancar() {
        contextRunner
                .withPropertyValues("app.media.public-prefix=api/identity/media")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("MEDIA_PUBLIC_PREFIX"));
    }
}
