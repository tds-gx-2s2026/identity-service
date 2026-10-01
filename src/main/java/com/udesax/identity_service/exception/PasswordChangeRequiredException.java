package com.udesax.identity_service.exception;

public class PasswordChangeRequiredException extends RuntimeException {
    public PasswordChangeRequiredException() {
        super("Tenés que cambiar la contraseña temporal antes de ingresar.");
    }
}
