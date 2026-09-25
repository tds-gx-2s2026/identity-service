package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.exception.InvalidImageException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
public class LocalImageStorage implements ImageStorage {
    private final Path root;

    public LocalImageStorage(@Value("${app.media.root:./data/media}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    @Override
    public String store(InputStream stream, long maxBytes, String extension) throws IOException {
        Files.createDirectories(root);
        String key = UUID.randomUUID() + "." + extension;
        Path target = resolve(key);
        try (InputStream limited = new SizeLimitedInputStream(stream, maxBytes)) {
            Files.copy(limited, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (RuntimeException | IOException exception) {
            Files.deleteIfExists(target);
            throw exception;
        }
        return key;
    }

    @Override
    public Resource load(String key) {
        if (!ImageKeys.isValid(key)) {
            throw new ImageNotFoundException("Imagen no encontrada");
        }
        Path file = resolve(key);
        if (!Files.isRegularFile(file)) {
            throw new ImageNotFoundException("Imagen no encontrada");
        }
        return new FileSystemResource(file);
    }

    @Override
    public void delete(String key) {
        if (key == null) return;
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException exception) {
            throw new IllegalStateException("No se pudo eliminar la imagen anterior", exception);
        }
    }

    private Path resolve(String key) {
        Path resolved = root.resolve(key).normalize();
        if (!resolved.startsWith(root)) throw new InvalidImageException("Ruta de imagen inválida");
        return resolved;
    }

    private static final class SizeLimitedInputStream extends FilterInputStream {
        private final long maxBytes;
        private long count;

        private SizeLimitedInputStream(InputStream input, long maxBytes) {
            super(input);
            this.maxBytes = maxBytes;
        }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value >= 0) add(1);
            return value;
        }

        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            int read = super.read(bytes, offset, length);
            if (read > 0) add(read);
            return read;
        }

        private void add(int amount) {
            count += amount;
            if (count > maxBytes) throw new InvalidImageException("La imagen supera el tamaño permitido");
        }
    }
}
