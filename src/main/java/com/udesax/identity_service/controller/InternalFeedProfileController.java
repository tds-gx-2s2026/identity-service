package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.FeedProfileResponse;
import com.udesax.identity_service.dto.FeedProfilesRequest;
import com.udesax.identity_service.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
public class InternalFeedProfileController {

    private final UserService userService;

    @PostMapping("/profiles")
    public List<FeedProfileResponse> profiles(@Valid @RequestBody FeedProfilesRequest request) {
        return userService.activeUsers(request.ids()).stream()
                .map(FeedProfileResponse::from)
                .toList();
    }
}
