package com.udesax.identity_service.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class ImageCleanup {
    private static final Logger log = LoggerFactory.getLogger(ImageCleanup.class);
    private final ImageStorage storage;

    public ImageCleanup(ImageStorage storage) {
        this.storage = storage;
    }

    public void deleteAfterCommit(String key) {
        if (key == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    safeDelete(key);
                }
            });
        } else {
            safeDelete(key);
        }
    }

    public void deleteOnRollback(String key) {
        if (key == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        safeDelete(key);
                    }
                }
            });
        }
    }

    private void safeDelete(String key) {
        try {
            storage.delete(key);
        } catch (Exception exception) {
            log.warn("Falla al eliminar imagen {}: {}", key, exception.getMessage(), exception);
        }
    }
}
