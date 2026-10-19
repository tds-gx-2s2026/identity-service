package com.udesax.identity_service.service;

/**
 * Seguidores (social) y posts propios (post) de una cuenta, para el detalle del
 * Backoffice (#53/#160). Cada uno queda en null si su servicio no respondio.
 */
public record UserActivityCounts(Long followers, Long posts) {}
