package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.DeleteAccountRequest;
import com.udesax.identity_service.service.AccountDeletionService;
import com.udesax.identity_service.service.PasswordChangeService;
import com.udesax.identity_service.service.PrivacyChangeService;
import com.udesax.identity_service.service.ProfileImageService;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserControllerDeletionTest {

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
    void deleteEndpointDelegatesAccountDeletionService() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String password = "password123";
        DeleteAccountRequest request = new DeleteAccountRequest(password);

        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(userId);

        // Act
        ResponseEntity<Map<String, String>> response = userController.delete(request, authentication);

        // Assert: Service was called with correct parameters
        ArgumentCaptor<UUID> userIdCaptor = ArgumentCaptor.forClass(UUID.class);
        ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
        verify(accountDeletionService).deleteAccountWithPropagation(userIdCaptor.capture(), passwordCaptor.capture());

        assertThat(userIdCaptor.getValue()).isEqualTo(userId);
        assertThat(passwordCaptor.getValue()).isEqualTo(password);

        // Assert: Response indicates success
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).containsEntry("message", "Cuenta eliminada");
    }
}
