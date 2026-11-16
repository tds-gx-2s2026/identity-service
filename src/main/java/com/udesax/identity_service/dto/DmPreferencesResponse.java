package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;

/**
 * Preferencias de mensajes directos que consulta messaging-service (udesa-x#135).
 *
 * <p>La preferencia "permitir mensajes de cualquiera" es de #81 y todavía no existe: hasta
 * entonces nadie optó por recibirlos y solo rige el follow mutuo. Cuando se implemente #81,
 * el valor sale de la cuenta y el contrato no cambia.
 */
public record DmPreferencesResponse(boolean allowDmsFromAnyone) {

    public static DmPreferencesResponse from(User user) {
        return new DmPreferencesResponse(false);
    }
}
