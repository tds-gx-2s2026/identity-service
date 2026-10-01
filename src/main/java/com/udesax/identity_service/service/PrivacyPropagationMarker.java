package com.udesax.identity_service.service;

import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Marca o limpia el estado de propagación de privacidad en transacciones independientes.
 * Separado en su propio servicio para que el proxy de Spring aplique @Transactional (I4).
 */
@Service
@RequiredArgsConstructor
public class PrivacyPropagationMarker {

    private final UserRepository userRepository;

    /**
     * Limpia la marca sólo si sigue valiendo requestedAt (I4).
     * Devuelve true si limpió.
     */
    @Transactional
    public boolean clearPendingFollowsSync(UUID userId, Instant requestedAt) {
        return userRepository.clearPendingFollowsSync(userId, requestedAt) > 0;
    }
}
