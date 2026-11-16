package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Reconciliation sweep for user deletion propagation.
 * Identifies users with incomplete propagation and retries.
 * Injectable for testing, separate from scheduling infrastructure.
 */
@Service
@RequiredArgsConstructor
public class DeletionReconciliationService {

    private final UserRepository userRepository;
    private final DeletionPropagationService propagationService;

    /**
     * Sweep for users with incomplete deletion propagation.
     * Selects users with status = DELETED and at least one destination not yet propagated.
     * Retries propagation only for the failing destinations.
     */
    public void reconcile() {
        List<User> pendingUsers = userRepository.findByStatusAndPropagationIncomplete(AccountStatus.DELETED);

        for (User user : pendingUsers) {
            // Retry only the destinations that haven't been marked yet
            if (user.getSocialPropagatedAt() == null) {
                propagationService.propagateToSocial(user.getId());
            }
            if (user.getPostPropagatedAt() == null) {
                propagationService.propagateToPost(user.getId());
            }
            if (user.getMessagingPropagatedAt() == null) {
                propagationService.propagateToMessaging(user.getId());
            }
        }
    }
}
