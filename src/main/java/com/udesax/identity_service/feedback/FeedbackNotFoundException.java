package com.udesax.identity_service.feedback;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** 404 de la bandeja; un ResponseStatusException lo traduce GlobalExceptionHandler. */
public class FeedbackNotFoundException extends ResponseStatusException {
    public FeedbackNotFoundException() {
        super(HttpStatus.NOT_FOUND, "No se encontró el reporte");
    }
}
