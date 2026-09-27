package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.InvalidCredentialsException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AccountDeletionServiceTest {

    @Mock
    private UserService userService;

    @Mock
    private DeletionPropagationService deletionPropagationService;

    @InjectMocks
    private AccountDeletionService accountDeletionService;

    @Test
    void deleteAccountWithPropagationCallsDeletionThenPropagation() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String password = "password123";

        // Act
        accountDeletionService.deleteAccountWithPropagation(userId, password);

        // Assert: Deletion happens before propagation
        InOrder inOrder = inOrder(userService, deletionPropagationService);
        inOrder.verify(userService).deleteAccount(userId, password);
        inOrder.verify(deletionPropagationService).propagateDeletion(userId);
    }

    @Test
    void deleteAccountWithPropagationPropagatesEvenIfNoExceptionThrown() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String password = "password123";

        // Act
        accountDeletionService.deleteAccountWithPropagation(userId, password);

        // Assert
        verify(userService).deleteAccount(userId, password);
        verify(deletionPropagationService).propagateDeletion(userId);
    }

    @Test
    void deleteAccountWithIncorrectPasswordDoesNotPropagate() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String password = "wrongpassword";
        doThrow(new InvalidCredentialsException())
                .when(userService).deleteAccount(userId, password);

        // Act & Assert
        assertThatThrownBy(() -> accountDeletionService.deleteAccountWithPropagation(userId, password))
                .isInstanceOf(InvalidCredentialsException.class);

        // Verify propagation was NOT called
        verify(deletionPropagationService, never()).propagateDeletion(userId);
    }

}
