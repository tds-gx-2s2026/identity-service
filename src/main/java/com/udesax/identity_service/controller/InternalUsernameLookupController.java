package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.UsernameLookupResponse;
import com.udesax.identity_service.dto.UsernamesRequest;
import com.udesax.identity_service.service.UserService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Resolución de menciones para post-service (udesa-x#108). */
@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
public class InternalUsernameLookupController {

    private final UserService userService;

    @PostMapping("/by-usernames")
    public List<UsernameLookupResponse> byUsernames(@Valid @RequestBody UsernamesRequest request) {
        return userService.activeUsersByUsernames(request.usernames()).stream()
                .map(UsernameLookupResponse::from)
                .toList();
    }
}
