package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrivacyReconciliationServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PrivacyPropagationService propagationService;

    @InjectMocks
    private PrivacyReconciliationService reconciliationService;

    @Test
    void reintentaCadaIdPendiente() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        when(userRepository.findIdsWithPendingFollowsSync(AccountStatus.ACTIVE))
                .thenReturn(List.of(id1, id2));

        reconciliationService.reconcile();

        verify(propagationService).acceptPendingFollows(id1);
        verify(propagationService).acceptPendingFollows(id2);
    }

    @Test
    void sinPendientesNoPropaga() {
        when(userRepository.findIdsWithPendingFollowsSync(AccountStatus.ACTIVE))
                .thenReturn(List.of());

        reconciliationService.reconcile();

        verify(propagationService, never()).acceptPendingFollows(any());
    }
}
