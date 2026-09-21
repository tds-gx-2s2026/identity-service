package com.udesax.identity_service.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class DeletionReconciliationSchedulerTest {

    @Mock
    private DeletionReconciliationService reconciliationService;

    @InjectMocks
    private DeletionReconciliationScheduler scheduler;

    @Test
    void reconcileUserDeletionPropagationDelegatestoService() {
        // Act
        scheduler.reconcileUserDeletionPropagation();

        // Assert
        verify(reconciliationService).reconcile();
    }
}
