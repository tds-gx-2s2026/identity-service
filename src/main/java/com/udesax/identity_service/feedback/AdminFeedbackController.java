package com.udesax.identity_service.feedback;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bandeja de feedback del backoffice (#61). /admin/** ya exige MODERATOR o SUPERADMIN en SecurityConfig. */
@RestController
@RequestMapping("/admin/feedback")
@RequiredArgsConstructor
public class AdminFeedbackController {

    private final AdminFeedbackService service;

    @GetMapping({"", "/"})
    public ResponseEntity<AdminFeedbackPage> list(
            @RequestParam(defaultValue = "OPEN") @Pattern(regexp = "OPEN|RESOLVED|ALL") String status,
            @RequestParam(defaultValue = "0") @Pattern(regexp = "[0-9]+") @DecimalMax("99999") String page,
            Authentication authentication) {
        AdminFeedbackPage body =
                service.list(actor(authentication), FeedbackInboxFilter.valueOf(status), Integer.parseInt(page));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @PostMapping("/{id}/read")
    public AdminFeedbackItem markRead(@PathVariable UUID id, Authentication authentication) {
        return service.markRead(actor(authentication), id);
    }

    @PostMapping("/{id}/resolve")
    public AdminFeedbackItem resolve(@PathVariable UUID id, Authentication authentication) {
        return service.resolve(actor(authentication), id);
    }

    private static UUID actor(Authentication authentication) {
        return (UUID) authentication.getPrincipal();
    }
}
