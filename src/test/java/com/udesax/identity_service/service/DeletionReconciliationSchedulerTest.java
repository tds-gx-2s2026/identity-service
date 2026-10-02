package com.udesax.identity_service.service;

import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
