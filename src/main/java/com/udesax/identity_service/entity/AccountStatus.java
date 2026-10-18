package com.udesax.identity_service.entity;

public enum AccountStatus {
    ACTIVE,
    SUSPENDED,
    // #133: puesta automaticamente por social-service al acumular denuncias.
    UNDER_REVIEW,
    DELETED
}
