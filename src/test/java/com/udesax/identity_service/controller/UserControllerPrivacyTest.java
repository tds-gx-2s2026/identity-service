package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.UpdatePrivacyRequest;
import com.udesax.identity_service.dto.UserProfileResponse;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.service.AccountDeletionService;
import com.udesax.identity_service.service.PasswordChangeService;
import com.udesax.identity_service.service.PrivacyChangeService;
import com.udesax.identity_service.service.ProfileImageService;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserControllerPrivacyTest {

    @Mock
    private UserService userService;

    @Mock
    private AccountDeletionService accountDeletionService;

    @Mock
    private PasswordChangeService passwordChangeService;

    @Mock
    private ProfileImageService profileImageService;

    @Mock
    private PrivacyChangeService privacyChangeService;

    @InjectMocks
    private UserController userController;

    @Test
    void updatePrivacyDelegaEnElOrquestador() {
        UUID userId = UUID.randomUUID();
        UpdatePrivacyRequest request = new UpdatePrivacyRequest(false);
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(userId);

        User updatedUser = new User();
        updatedUser.setId(userId);
        updatedUser.setUsername("@testuser");
        updatedUser.setDisplayName("Test");
        updatedUser.setRole(Role.USER);
        updatedUser.setStatus(AccountStatus.ACTIVE);
        updatedUser.setCreatedAt(Instant.now());
        updatedUser.setPrivate(false);

        when(privacyChangeService.updatePrivacyWithPropagation(userId, request)).thenReturn(updatedUser);

        UserProfileResponse response = userController.updatePrivacy(request, authentication);

        verify(privacyChangeService).updatePrivacyWithPropagation(userId, request);
        assertThat(response.isPrivate()).isFalse();
        assertThat(response.id()).isEqualTo(userId);
    }
}
