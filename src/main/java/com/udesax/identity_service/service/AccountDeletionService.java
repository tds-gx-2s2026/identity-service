package com.udesax.identity_service.service;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Orchestrates account deletion with post-commit fan-out.
 * Separates the transactional deletion from the propagation step to ensure
 * the deletion persists even if propagation to social/post services fails.
 */
@Service
@RequiredArgsConstructor
public class AccountDeletionService {

    private final UserService userService;
    private final DeletionPropagationService propagationService;

    /**
     * Delete an account and propagate deletion to social and post services.
     * The deletion always persists, even if propagation fails.
     * Propagation failures do not propagate to the caller.
     *
     * @param userId the ID of the user to delete
     * @param password the user's password (for validation)
     */
    public void deleteAccountWithPropagation(UUID userId, String password) {
        // Step 1: perform the transactional deletion (validates password, sets status, revokes tokens, etc.)
        userService.deleteAccount(userId, password);

        // Step 2: after commit, propagate deletion to external services
        // Failures here do NOT affect the deletion which is already persisted
        propagationService.propagateDeletion(userId);
    }
}
