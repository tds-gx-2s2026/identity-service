package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.AdminAccountResponse;
import com.udesax.identity_service.dto.CreateAdminRequest;
import com.udesax.identity_service.dto.TemporaryCredentialResponse;
import com.udesax.identity_service.service.AdminAccountService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Gestión de administradores (#50). SecurityConfig la restringe a SUPERADMIN. */
@RestController
@RequestMapping("/admin/admins")
@RequiredArgsConstructor
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    @PostMapping
    public ResponseEntity<TemporaryCredentialResponse> create(
            @Valid @RequestBody CreateAdminRequest request, Authentication authentication) {
        TemporaryCredentialResponse body = TemporaryCredentialResponse.from(adminAccountService.create(
                UserController.userId(authentication),
                request.email(),
                request.username(),
                request.displayName(),
                request.role()));
        // La contraseña temporal viaja una sola vez: que ningún intermediario la guarde.
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @GetMapping
    public List<AdminAccountResponse> list(Authentication authentication) {
        return adminAccountService.list(UserController.userId(authentication)).stream()
                .map(AdminAccountResponse::from)
                .toList();
    }

    @PostMapping("/{id}/temporary-password")
    public ResponseEntity<TemporaryCredentialResponse> regenerate(
            @PathVariable UUID id, Authentication authentication) {
        TemporaryCredentialResponse body = TemporaryCredentialResponse.from(
                adminAccountService.regenerate(UserController.userId(authentication), id));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
