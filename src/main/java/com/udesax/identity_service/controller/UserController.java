package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.ChangePasswordRequest;
import com.udesax.identity_service.dto.DeleteAccountRequest;
import com.udesax.identity_service.dto.UpdatePrivacyRequest;
import com.udesax.identity_service.dto.UpdateProfileRequest;
import com.udesax.identity_service.dto.UserProfileResponse;
import com.udesax.identity_service.service.AccountDeletionService;
import com.udesax.identity_service.service.PasswordChangeService;
import com.udesax.identity_service.service.PrivacyChangeService;
import com.udesax.identity_service.service.ProfileImageService;
import com.udesax.identity_service.service.UserService;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/users/me")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;
    private final AccountDeletionService accountDeletionService;
    private final PasswordChangeService passwordChangeService;
    private final ProfileImageService profileImageService;
    private final PrivacyChangeService privacyChangeService;

    @GetMapping
    public UserProfileResponse me(Authentication authentication) {
        return UserProfileResponse.from(userService.activeUser(userId(authentication)));
    }

    @PatchMapping
    public UserProfileResponse update(@Valid @RequestBody UpdateProfileRequest request, Authentication authentication) {
        return UserProfileResponse.from(userService.updateProfile(userId(authentication), request));
    }

    @PatchMapping("/privacy")
    public UserProfileResponse updatePrivacy(
            @Valid @RequestBody UpdatePrivacyRequest request, Authentication authentication) {
        return UserProfileResponse.from(
                privacyChangeService.updatePrivacyWithPropagation(userId(authentication), request));
    }

    @DeleteMapping
    public ResponseEntity<Map<String, String>> delete(
            @Valid @RequestBody DeleteAccountRequest request, Authentication authentication) {
        accountDeletionService.deleteAccountWithPropagation(userId(authentication), request.password());
        return ResponseEntity.ok(Map.of("message", "Cuenta eliminada"));
    }

    @PutMapping("/password")
    public ResponseEntity<Map<String, String>> changePassword(
            @Valid @RequestBody ChangePasswordRequest request, Authentication authentication) {
        passwordChangeService.change(userId(authentication), request);
        return ResponseEntity.ok(Map.of("message", "Contraseña modificada; iniciá sesión nuevamente"));
    }

    static UUID userId(Authentication authentication) {
        return (UUID) authentication.getPrincipal();
    }

    @PutMapping(value = "/avatar", consumes = "multipart/form-data")
    public UserProfileResponse updateAvatar(@RequestPart("file") MultipartFile file, Authentication authentication) {
        return UserProfileResponse.from(profileImageService.updateAvatar(userId(authentication), file));
    }

    @DeleteMapping("/avatar")
    public UserProfileResponse deleteAvatar(Authentication authentication) {
        return UserProfileResponse.from(profileImageService.deleteAvatar(userId(authentication)));
    }

    @PutMapping(value = "/header", consumes = "multipart/form-data")
    public UserProfileResponse updateHeader(@RequestPart("file") MultipartFile file, Authentication authentication) {
        return UserProfileResponse.from(profileImageService.updateHeader(userId(authentication), file));
    }

    @DeleteMapping("/header")
    public UserProfileResponse deleteHeader(Authentication authentication) {
        return UserProfileResponse.from(profileImageService.deleteHeader(userId(authentication)));
    }
}
