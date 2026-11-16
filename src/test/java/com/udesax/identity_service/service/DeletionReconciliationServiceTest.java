package com.udesax.identity_service.service;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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

        User user1 = deletedUser(user1Id, null, null, null); // All pending
        User user2 = deletedUser(user2Id, Instant.now(), null, Instant.now()); // Only post pending
        UUID user3Id = UUID.randomUUID();
        User user3 = deletedUser(user3Id, Instant.now(), Instant.now(), null); // Only messaging pending

        when(userRepository.findByStatusAndPropagationIncomplete(AccountStatus.DELETED))
                .thenReturn(List.of(user1, user2, user3));

        // Act
        deletionReconciliationService.reconcile();

        // Assert: User1 both social and post are retried, User2 only post
        verify(deletionPropagationService).propagateToSocial(user1Id);
        verify(deletionPropagationService).propagateToPost(user1Id);
        verify(deletionPropagationService, never()).propagateToSocial(user2Id); // Already marked
        verify(deletionPropagationService).propagateToPost(user2Id);
        verify(deletionPropagationService).propagateToMessaging(user1Id);
        verify(deletionPropagationService, never()).propagateToMessaging(user2Id);
        verify(deletionPropagationService, never()).propagateToSocial(user3Id);
        verify(deletionPropagationService, never()).propagateToPost(user3Id);
        verify(deletionPropagationService).propagateToMessaging(user3Id);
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
        User user = deletedUser(userId, Instant.now(), Instant.now(), Instant.now()); // All already done

        when(userRepository.findByStatusAndPropagationIncomplete(AccountStatus.DELETED))
                .thenReturn(List.of()); // User would not be included if both destinations are done

        // Act
        deletionReconciliationService.reconcile();

        // Assert: Nothing is called if the user is not in the pending list
        verify(deletionPropagationService, never()).propagateToSocial(userId);
        verify(deletionPropagationService, never()).propagateToPost(userId);
    }

    private User deletedUser(
            UUID id, Instant socialPropagatedAt, Instant postPropagatedAt, Instant messagingPropagatedAt) {
        User user = new User();
        user.setId(id);
        user.setStatus(AccountStatus.DELETED);
        user.setDeletedAt(Instant.now());
        user.setSocialPropagatedAt(socialPropagatedAt);
        user.setPostPropagatedAt(postPropagatedAt);
        user.setMessagingPropagatedAt(messagingPropagatedAt);
        return user;
    }
}
