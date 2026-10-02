package com.udesax.identity_service.exception;

public class InvalidUsernameFormatException extends RuntimeException {
    public InvalidUsernameFormatException(String username) {
        super(
                "El username debe comenzar con @, tener entre 4 y 15 caracteres y usar solo letras, números o guiones bajos: "
                        + username);
    }
}
