package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UpdatePrivacyRequest;
import com.udesax.identity_service.entity.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrivacyChangeServiceTest {

    @Mock
    private UserService userService;

    @Mock
    private PrivacyPropagationService propagationService;

    @InjectMocks
    private PrivacyChangeService privacyChangeService;

    @Test
    void conMarcaPendienteDisparaLaPropagacionDespuesDePersistir() {
        UUID userId = UUID.randomUUID();
        UpdatePrivacyRequest request = new UpdatePrivacyRequest(false);
        User savedUser = new User();
        savedUser.setId(userId);
        savedUser.setPrivate(false);
        savedUser.setPendingFollowsSyncRequestedAt(Instant.now());

        when(userService.updatePrivacy(userId, request)).thenReturn(savedUser);

        User result = privacyChangeService.updatePrivacyWithPropagation(userId, request);

        InOrder inOrder = inOrder(userService, propagationService);
        inOrder.verify(userService).updatePrivacy(userId, request);
        inOrder.verify(propagationService).acceptPendingFollows(userId);
        assertThat(result).isSameAs(savedUser);
    }

    @Test
    void devuelveElUsuarioPersistidoAunqueLaPropagacionNoConfirme() {
        UUID userId = UUID.randomUUID();
        UpdatePrivacyRequest request = new UpdatePrivacyRequest(false);
        User savedUser = new User();
        savedUser.setId(userId);
        savedUser.setPrivate(false);
        savedUser.setPendingFollowsSyncRequestedAt(Instant.now());

        when(userService.updatePrivacy(userId, request)).thenReturn(savedUser);
        // Simulamos que la propagacion no hace nada (o no confirma la limpieza de la marca)
        doAnswer(invocation -> null).when(propagationService).acceptPendingFollows(userId);

        User result = privacyChangeService.updatePrivacyWithPropagation(userId, request);

        assertThat(result).isNotNull();
        assertThat(result.isPrivate()).isFalse();
        assertThat(result.getPendingFollowsSyncRequestedAt()).isNotNull();
        assertThat(result).isSameAs(savedUser);
    }

    @Test
    void alPasarAPrivadaNoPropaga() {
        UUID userId = UUID.randomUUID();
        UpdatePrivacyRequest request = new UpdatePrivacyRequest(true);
        User savedUser = new User();
        savedUser.setId(userId);
        savedUser.setPrivate(true);
        savedUser.setPendingFollowsSyncRequestedAt(null);

        when(userService.updatePrivacy(userId, request)).thenReturn(savedUser);

        User result = privacyChangeService.updatePrivacyWithPropagation(userId, request);

        assertThat(result.isPrivate()).isTrue();
        verify(propagationService, never()).acceptPendingFollows(userId);
    }
}
