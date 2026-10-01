package com.udesax.identity_service.exception;

public class InvalidAdminRoleException extends RuntimeException {
    public InvalidAdminRoleException() {
        super("El rol debe ser MODERATOR o SUPERADMIN");
    }
}
