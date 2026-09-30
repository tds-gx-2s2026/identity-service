package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.AdminUserResponse;
import com.udesax.identity_service.dto.SuspendUserRequest;
import com.udesax.identity_service.service.AdminUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/admin/users")
@RequiredArgsConstructor
public class AdminUserController {
    private final AdminUserService adminUserService;

    @GetMapping("/lookup")
    public AdminUserResponse lookup(@RequestParam("q") String query) {
        return AdminUserResponse.from(adminUserService.lookup(query));
    }

    @PostMapping("/{id}/suspend")
    public AdminUserResponse suspend(@PathVariable UUID id, @Valid @RequestBody SuspendUserRequest request,
            Authentication authentication) {
        return AdminUserResponse.from(adminUserService.suspend(actorId(authentication), id, request.reason()));
    }

    @PostMapping("/{id}/reactivate")
    public AdminUserResponse reactivate(@PathVariable UUID id, Authentication authentication) {
        return AdminUserResponse.from(adminUserService.reactivate(actorId(authentication), id));
    }

    private UUID actorId(Authentication authentication) {
        return UserController.userId(authentication);
    }
}
