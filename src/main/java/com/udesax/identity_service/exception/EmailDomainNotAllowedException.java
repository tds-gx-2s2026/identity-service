package com.udesax.identity_service.exception;

import java.util.List;

public class EmailDomainNotAllowedException extends RuntimeException {
    public EmailDomainNotAllowedException(List<String> allowedDomains) {
        super("El email debe pertenecer a un dominio autorizado: " + String.join(", ", allowedDomains));
    }
}
