package com.udesax.identity_service.exception;

public class ImageKeyCollisionException extends RuntimeException {
    public ImageKeyCollisionException() {
        super("Almacenamiento de imágenes no disponible");
    }

    public ImageKeyCollisionException(String message) {
        super(message);
    }

    public ImageKeyCollisionException(String message, Throwable cause) {
        super(message, cause);
    }
}
