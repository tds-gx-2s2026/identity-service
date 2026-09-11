package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.UserPrivacyResponse;
import com.udesax.identity_service.dto.PublicProfileResponse;
import com.udesax.identity_service.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
public class InternalUserController {

    private final UserService userService;

    @GetMapping("/{id}")
    public UserPrivacyResponse privacy(@PathVariable UUID id) {
        return UserPrivacyResponse.from(userService.activeUser(id));
    }

    @GetMapping("/{id}/profile")
    public PublicProfileResponse profile(@PathVariable UUID id) {
        return PublicProfileResponse.from(userService.activeUser(id));
    }
}
