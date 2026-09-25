package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Barrido periódico de reconciliación para la propagación de privacidad a Social.
 * Identifica usuarios con aceptación de follows pendiente y reintenta.
 * Inyectable para tests, separado de la infraestructura de scheduling.
 */
@Service
@RequiredArgsConstructor
public class PrivacyReconciliationService {

    private final UserRepository userRepository;
    private final PrivacyPropagationService propagationService;

    public void reconcile() {
        List<UUID> pendingIds = userRepository.findIdsWithPendingFollowsSync(AccountStatus.ACTIVE);
        for (UUID id : pendingIds) {
            propagationService.acceptPendingFollows(id);
        }
    }
}
