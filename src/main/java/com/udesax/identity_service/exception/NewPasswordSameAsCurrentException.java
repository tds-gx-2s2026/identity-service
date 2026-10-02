package com.udesax.identity_service.exception;

public class NewPasswordSameAsCurrentException extends RuntimeException {
    public NewPasswordSameAsCurrentException() {
        super("La nueva contraseña no puede ser igual a la actual");
    }
}
