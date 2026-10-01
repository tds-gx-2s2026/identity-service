package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.ImageNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalImageStorageTest {

    @TempDir
    Path tempDir;

    private LocalImageStorage storage;

    @BeforeEach
    void setUp() {
        storage = new LocalImageStorage(tempDir.toString());
    }

    @Test
    void loadDeKeyInexistenteLanzaImagenNoEncontrada() {
        String nonExistentKey = UUID.randomUUID() + ".png";
        assertThatThrownBy(() -> storage.load(nonExistentKey))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");
    }

    @Test
    void loadDeKeyInvalidaLanzaImagenNoEncontrada() {
        assertThatThrownBy(() -> storage.load("invalido.png"))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");

        assertThatThrownBy(() -> storage.load("../archivo.jpg"))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");

        assertThatThrownBy(() -> storage.load(null))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");
    }

    @Test
    void storeYLoadConFirmaNueva() throws Exception {
        byte[] content = "image-bytes".getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream stream = new ByteArrayInputStream(content);

        String key = storage.store(stream, content.length, 1024 * 1024, "png");

        assertThat(ImageKeys.isValid(key)).isTrue();
        assertThat(key).endsWith(".png");

        Resource resource = storage.load(key);
        assertThat(resource.exists()).isTrue();
        assertThat(resource.getInputStream().readAllBytes()).isEqualTo(content);
    }
}
