package com.udesax.identity_service.exception;

public class TermsNotAcceptedException extends RuntimeException {

    public TermsNotAcceptedException() {
        super("Los términos y la política de privacidad deben ser aceptados");
    }
}
