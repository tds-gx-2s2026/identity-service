package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.AdminAuditPage;
import com.udesax.identity_service.service.AdminAuditService;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/audit-logs")
@RequiredArgsConstructor
public class AdminAuditController {

    private final AdminAuditService adminAuditService;

    @GetMapping({"", "/"})
    public ResponseEntity<AdminAuditPage> list(
            @RequestParam(defaultValue = "0") @Pattern(regexp = "[0-9]+") @DecimalMax("99999") String page,
            Authentication authentication) {
        AdminAuditPage body = adminAuditService.list(UserController.userId(authentication), Integer.parseInt(page));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
