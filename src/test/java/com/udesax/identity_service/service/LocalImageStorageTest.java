package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.ImageNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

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
}
