package com.udesax.identity_service.service;

import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrivacyPropagationMarkerTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private PrivacyPropagationMarker privacyPropagationMarker;

    @Test
    void clearPendingFollowsSyncDelegaEnElRepositorioYDevuelveTrueSiActualizo() {
        UUID userId = UUID.randomUUID();
        Instant requestedAt = Instant.now();
        when(userRepository.clearPendingFollowsSync(userId, requestedAt)).thenReturn(1);

        boolean cleared = privacyPropagationMarker.clearPendingFollowsSync(userId, requestedAt);

        assertThat(cleared).isTrue();
        verify(userRepository).clearPendingFollowsSync(userId, requestedAt);
    }

    @Test
    void clearPendingFollowsSyncDevuelveFalseSiNoHuboFilasAfectadas() {
        UUID userId = UUID.randomUUID();
        Instant requestedAt = Instant.now();
        when(userRepository.clearPendingFollowsSync(userId, requestedAt)).thenReturn(0);

        boolean cleared = privacyPropagationMarker.clearPendingFollowsSync(userId, requestedAt);

        assertThat(cleared).isFalse();
        verify(userRepository).clearPendingFollowsSync(userId, requestedAt);
    }
}
