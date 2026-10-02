package com.udesax.identity_service.service;

import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PrivacyReconciliationSchedulerTest {

    @Mock
    private PrivacyReconciliationService reconciliationService;

    @InjectMocks
    private PrivacyReconciliationScheduler scheduler;

    @Test
    void delegaEnElServicioDeReconciliacion() {
        scheduler.reconcilePendingFollowsSync();

        verify(reconciliationService).reconcile();
    }
}
