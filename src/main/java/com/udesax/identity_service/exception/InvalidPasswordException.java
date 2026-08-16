package com.udesax.identity_service.exception;

public class InvalidPasswordException extends RuntimeException {
    public InvalidPasswordException() {
        super("La contraseña debe tener al menos 8 caracteres, una mayúscula y un número");
    }
}
