package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Marks propagation timestamps for deleted users.
 * Separated into its own service to ensure Spring's AOP proxy applies @Transactional.
 * Each marking method runs in its own transaction, meeting spec requirement 4.1.4.
 */
@Service
@RequiredArgsConstructor
public class DeletionPropagationMarker {

    private final UserRepository userRepository;

    /**
     * Mark social propagation as successful in its own transaction.
     * Called from DeletionPropagationService after successful HTTP call.
     *
     * @param userId the ID of the deleted user
     */
    @Transactional
    public void markSocialPropagated(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
        user.setSocialPropagatedAt(Instant.now());
        userRepository.save(user);
    }

    /**
     * Mark post propagation as successful in its own transaction.
     * Called from DeletionPropagationService after successful HTTP call.
     *
     * @param userId the ID of the deleted user
     */
    @Transactional
    public void markPostPropagated(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
        user.setPostPropagatedAt(Instant.now());
        userRepository.save(user);
    }

    /** Marks messaging propagation (udesa-x#135) as successful in its own transaction. */
    @Transactional
    public void markMessagingPropagated(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
        user.setMessagingPropagatedAt(Instant.now());
        userRepository.save(user);
    }
}
