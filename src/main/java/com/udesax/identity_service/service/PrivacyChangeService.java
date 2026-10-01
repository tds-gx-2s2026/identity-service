package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UpdatePrivacyRequest;
import com.udesax.identity_service.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Orquestador no transaccional del cambio de privacidad y propagación.
 * Separa la persistencia del cambio de la llamada HTTP remota para asegurar
 * que una falla en Social no revierta la privacidad confirmada (D2).
 */
@Service
@RequiredArgsConstructor
public class PrivacyChangeService {

    private final UserService userService;
    private final PrivacyPropagationService propagationService;

    public User updatePrivacyWithPropagation(UUID userId, UpdatePrivacyRequest request) {
        User saved = userService.updatePrivacy(userId, request);
        if (!saved.isPrivate() && saved.getPendingFollowsSyncRequestedAt() != null) {
            propagationService.acceptPendingFollows(userId);
        }
        return saved;
    }
}
