package com.udesax.identity_service.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImageCleanupTest {

    @Mock
    private ImageStorage storage;

    private ImageCleanup cleanup;

    @BeforeEach
    void setUp() {
        cleanup = new ImageCleanup(storage);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void borraDespuesDelCommitYNoAntes() {
        TransactionSynchronizationManager.initSynchronization();

        cleanup.deleteAfterCommit("old.jpg");

        verify(storage, never()).delete(any());

        triggerCommit();

        verify(storage).delete("old.jpg");
    }

    @Test
    void noBorraDespuesDeCommitSiHayRollback() {
        TransactionSynchronizationManager.initSynchronization();

        cleanup.deleteAfterCommit("old.jpg");

        triggerRollback();

        verify(storage, never()).delete(any());
    }

    @Test
    void borraElNuevoSoloAnteRollback() {
        TransactionSynchronizationManager.initSynchronization();

        cleanup.deleteOnRollback("new.jpg");

        verify(storage, never()).delete(any());

        triggerRollback();

        verify(storage).delete("new.jpg");
    }

    @Test
    void sinTransaccionActivaDeleteAfterCommitBorraEnElMomento() {
        cleanup.deleteAfterCommit("old.jpg");

        verify(storage).delete("old.jpg");
    }

    @Test
    void sinTransaccionActivaDeleteOnRollbackNoBorra() {
        cleanup.deleteOnRollback("new.jpg");

        verifyNoInteractions(storage);
    }

    @Test
    void keyNullEsNoOp() {
        TransactionSynchronizationManager.initSynchronization();

        cleanup.deleteAfterCommit(null);
        cleanup.deleteOnRollback(null);

        triggerCommit();
        triggerRollback();

        verifyNoInteractions(storage);
    }

    @Test
    void fallaDelStorageSeRegistraYNoSePropaga() {
        TransactionSynchronizationManager.initSynchronization();

        doThrow(new RuntimeException("Storage failure")).when(storage).delete("failing.jpg");

        cleanup.deleteAfterCommit("failing.jpg");

        assertThatCode(this::triggerCommit).doesNotThrowAnyException();
        verify(storage).delete("failing.jpg");
    }

    private void triggerCommit() {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        for (TransactionSynchronization sync : synchronizations) {
            sync.afterCommit();
            sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
        }
    }

    private void triggerRollback() {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        for (TransactionSynchronization sync : synchronizations) {
            sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }
    }
}
