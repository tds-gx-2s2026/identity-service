package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;

/**
 * Detalle de usuario del Backoffice (#53/#160). Los contadores vienen de social
 * y de post; quedan en null si ese servicio no respondio.
 */
public record AdminUserDetail(User user, Long followersCount, Long postsCount) {}
