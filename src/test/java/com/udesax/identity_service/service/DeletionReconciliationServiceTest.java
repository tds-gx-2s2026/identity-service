package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeletionReconciliationServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private DeletionPropagationService deletionPropagationService;

    @InjectMocks
    private DeletionReconciliationService deletionReconciliationService;

    @Test
    void reconcileRetriesOnlyPendingDestinations() {
        // Arrange
        UUID user1Id = UUID.randomUUID();
        UUID user2Id = UUID.randomUUID();

        User user1 = deletedUser(user1Id, null, null); // Both pending
        User user2 = deletedUser(user2Id, Instant.now(), null); // Social done, post pending

        when(userRepository.findByStatusAndPropagationIncomplete(AccountStatus.DELETED))
                .thenReturn(List.of(user1, user2));

        // Act
        deletionReconciliationService.reconcile();

        // Assert: User1 both social and post are retried, User2 only post
        verify(deletionPropagationService).propagateToSocial(user1Id);
        verify(deletionPropagationService).propagateToPost(user1Id);
        verify(deletionPropagationService, never()).propagateToSocial(user2Id); // Already marked
        verify(deletionPropagationService).propagateToPost(user2Id);
    }

    @Test
    void reconcileDoesNothingWhenNoUsersArePending() {
        // Arrange
        when(userRepository.findByStatusAndPropagationIncomplete(AccountStatus.DELETED))
                .thenReturn(List.of());

        // Act
        deletionReconciliationService.reconcile();

        // Assert
        verify(deletionPropagationService, never()).propagateToSocial(org.mockito.ArgumentMatchers.any());
        verify(deletionPropagationService, never()).propagateToPost(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void reconcileSkipsAlreadyPropagatedDestinations() {
        // Arrange
        UUID userId = UUID.randomUUID();
        User user = deletedUser(userId, Instant.now(), Instant.now()); // Both already done

        when(userRepository.findByStatusAndPropagationIncomplete(AccountStatus.DELETED))
                .thenReturn(List.of()); // User would not be included if both destinations are done

        // Act
        deletionReconciliationService.reconcile();

        // Assert: Nothing is called if the user is not in the pending list
        verify(deletionPropagationService, never()).propagateToSocial(userId);
        verify(deletionPropagationService, never()).propagateToPost(userId);
    }

    private User deletedUser(UUID id, Instant socialPropagatedAt, Instant postPropagatedAt) {
        User user = new User();
        user.setId(id);
        user.setStatus(AccountStatus.DELETED);
        user.setDeletedAt(Instant.now());
        user.setSocialPropagatedAt(socialPropagatedAt);
        user.setPostPropagatedAt(postPropagatedAt);
        return user;
    }
}
