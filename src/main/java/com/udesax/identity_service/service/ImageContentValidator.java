package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.InvalidImageException;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.FileCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Locale;

@Component
public class ImageContentValidator {
    private static final long MAX_PIXELS = 25_000_000L;

    public String validate(InputStream source) {
        try (FileCacheImageInputStream imageInput = new FileCacheImageInputStream(source, null)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) {
                throw invalid();
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(imageInput, true, false);
                String extension = extension(reader.getFormatName());
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
                    throw invalid();
                }

                // Decodificar fuerza a ImageIO a validar el contenido completo de la imagen;
                // no alcanza con reconocer los primeros magic bytes.
                BufferedImage decoded = reader.read(0);
                if (decoded == null) {
                    throw invalid();
                }
                return extension;
            } finally {
                reader.dispose();
            }
        } catch (InvalidImageException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw invalid();
        }
    }

    private String extension(String formatName) {
        return switch (formatName.toLowerCase(Locale.ROOT)) {
            case "png" -> "png";
            case "jpeg", "jpg" -> "jpg";
            default -> throw invalid();
        };
    }

    private InvalidImageException invalid() {
        return new InvalidImageException("Solo se aceptan imágenes JPG o PNG válidas");
    }
}
