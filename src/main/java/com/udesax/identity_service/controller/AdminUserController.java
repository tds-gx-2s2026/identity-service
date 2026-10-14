package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.AdminUserDetailResponse;
import com.udesax.identity_service.dto.AdminUserResponse;
import com.udesax.identity_service.dto.AdminUserSearchPage;
import com.udesax.identity_service.dto.SuspendUserRequest;
import com.udesax.identity_service.service.AdminUserService;
import com.udesax.identity_service.service.UserCsvExporter;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/users")
@RequiredArgsConstructor
public class AdminUserController {
    private static final MediaType TEXT_CSV = MediaType.parseMediaType("text/csv;charset=UTF-8");

    private final AdminUserService adminUserService;
    private final UserCsvExporter userCsvExporter;

    /** Buscador del Backoffice (#53/#160): parcial por email o handle, paginas de 20. */
    @GetMapping
    public AdminUserSearchPage search(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(value = "page", defaultValue = "0") int page) {
        return AdminUserSearchPage.from(adminUserService.search(query, page));
    }

    /** Detalle con seguidores y posts (#53/#160). Las rutas literales (lookup, export) tienen prioridad. */
    @GetMapping("/{id}")
    public AdminUserDetailResponse detail(@PathVariable UUID id) {
        return AdminUserDetailResponse.from(adminUserService.detail(id));
    }

    @GetMapping("/lookup")
    public AdminUserResponse lookup(@RequestParam("q") String query) {
        return AdminUserResponse.from(adminUserService.lookup(query));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(value = "status", required = false) String status,
            Authentication authentication) {
        byte[] csv = userCsvExporter.export(adminUserService.export(actorId(authentication), query, status));
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename("usuarios.csv")
                                .build()
                                .toString())
                // Datos personales: que ningun proxy ni el navegador guarde una copia.
                .cacheControl(CacheControl.noStore())
                .body(csv);
    }

    @PostMapping("/{id}/suspend")
    public AdminUserResponse suspend(
            @PathVariable UUID id, @Valid @RequestBody SuspendUserRequest request, Authentication authentication) {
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
