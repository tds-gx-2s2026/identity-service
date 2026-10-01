package com.udesax.identity_service.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Wrapper de scheduling delgado para la reconciliación periódica de privacidad.
 * Delega en PrivacyReconciliationService.
 * Se puede desactivar vía properties en entornos de test (app.privacy.reconcile-enabled=false).
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.privacy.reconcile-enabled", havingValue = "true", matchIfMissing = true)
public class PrivacyReconciliationScheduler {

    private final PrivacyReconciliationService reconciliationService;

    @Scheduled(fixedDelayString = "${app.privacy.reconcile-interval-ms:60000}")
    public void reconcilePendingFollowsSync() {
        reconciliationService.reconcile();
    }
}
