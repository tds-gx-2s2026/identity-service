package com.udesax.identity_service.entity;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class UserLifecycleCallbackTest {

    @Test
    void callbackSetsDeletedAtWhenStatusIsDeletedAndDeletedAtIsNull() {
        // Arrange
        User user = new User();
        user.setStatus(AccountStatus.DELETED);
        assertThat(user.getDeletedAt()).isNull();

        // Act: Invoke the lifecycle callback directly
        user.ensureDeletedAtSetOnStatusChange();

        // Assert: deletedAt should be set by the callback
        assertThat(user.getDeletedAt()).isNotNull();
    }

    @Test
    void callbackDoesNotOverwriteDeletedAtIfAlreadySet() {
        // Arrange
        User user = new User();
        user.setStatus(AccountStatus.DELETED);
        Instant originalDeletedAt = Instant.now().minusSeconds(3600);
        user.setDeletedAt(originalDeletedAt);

        // Act: Invoke the lifecycle callback directly
        user.ensureDeletedAtSetOnStatusChange();

        // Assert: deletedAt should not be overwritten by the callback (null guard prevents it)
        assertThat(user.getDeletedAt()).isEqualTo(originalDeletedAt);
    }

    @Test
    void callbackDoesNothingWhenStatusIsNotDeleted() {
        // Arrange
        User user = new User();
        user.setStatus(AccountStatus.ACTIVE);
        assertThat(user.getDeletedAt()).isNull();

        // Act: Invoke the lifecycle callback directly
        user.ensureDeletedAtSetOnStatusChange();

        // Assert: deletedAt should remain null (callback only acts on DELETED status)
        assertThat(user.getDeletedAt()).isNull();
    }
}
