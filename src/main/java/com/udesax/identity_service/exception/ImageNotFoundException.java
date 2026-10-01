package com.udesax.identity_service.exception;

public class ImageNotFoundException extends RuntimeException {
    public ImageNotFoundException() {
        super("Imagen no encontrada");
    }

    public ImageNotFoundException(String message) {
        super(message);
    }
}
