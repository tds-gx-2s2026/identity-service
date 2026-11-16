package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DeletionPropagationMarkerTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private DeletionPropagationMarker deletionPropagationMarker;

    @Test
    void markSocialPropagatedUpdatesTimestamp() {
        // Arrange
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        // Act
        deletionPropagationMarker.markSocialPropagated(userId);

        // Assert
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().getSocialPropagatedAt()).isNotNull();
        assertThat(userCaptor.getValue().getSocialPropagatedAt()).isBeforeOrEqualTo(Instant.now());
    }

    @Test
    void markPostPropagatedUpdatesTimestamp() {
        // Arrange
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        // Act
        deletionPropagationMarker.markPostPropagated(userId);

        // Assert
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().getPostPropagatedAt()).isNotNull();
        assertThat(userCaptor.getValue().getPostPropagatedAt()).isBeforeOrEqualTo(Instant.now());
    }

    @Test
    void markSocialPropagatedWithNonexistentUserThrowsUserNotFound() {
        // Arrange
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> deletionPropagationMarker.markSocialPropagated(userId))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void markPostPropagatedWithNonexistentUserThrowsUserNotFound() {
        // Arrange
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> deletionPropagationMarker.markPostPropagated(userId))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void markMessagingPropagatedUpdatesTimestamp() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        deletionPropagationMarker.markMessagingPropagated(userId);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().getMessagingPropagatedAt()).isNotNull();
        assertThat(userCaptor.getValue().getSocialPropagatedAt()).isNull();
    }

    @Test
    void markMessagingPropagatedWithNonexistentUserThrowsUserNotFound() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> deletionPropagationMarker.markMessagingPropagated(userId))
                .isInstanceOf(UserNotFoundException.class);
    }
}
