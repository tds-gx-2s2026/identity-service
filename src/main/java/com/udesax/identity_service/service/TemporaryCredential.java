package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;

/** Admin recién creado o regenerado junto con su contraseña temporal en claro, que no se persiste. */
public record TemporaryCredential(User admin, String temporaryPassword) {
}
