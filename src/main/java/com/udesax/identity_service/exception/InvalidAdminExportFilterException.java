package com.udesax.identity_service.exception;

public class InvalidAdminExportFilterException extends RuntimeException {
    public InvalidAdminExportFilterException() {
        super("Filtro de exportación inválido");
    }
}
