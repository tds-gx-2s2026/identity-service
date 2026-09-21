package com.udesax.identity_service.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled wrapper for deletion propagation reconciliation.
 * Thin layer that delegates to the injectable reconciliation service.
 * Can be disabled via property for testing.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.deletion.reconcile-enabled", havingValue = "true", matchIfMissing = true)
public class DeletionReconciliationScheduler {

    private final DeletionReconciliationService reconciliationService;

    @Scheduled(fixedDelayString = "${app.deletion.reconcile-interval-ms:60000}")
    public void reconcileUserDeletionPropagation() {
        reconciliationService.reconcile();
    }
}
