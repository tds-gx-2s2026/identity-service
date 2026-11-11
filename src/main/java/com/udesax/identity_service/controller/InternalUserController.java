package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.DmPreferencesResponse;
import com.udesax.identity_service.dto.PublicProfileResponse;
import com.udesax.identity_service.dto.UserPrivacyResponse;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.service.UserService;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
public class InternalUserController {

    private final UserService userService;

    @GetMapping("/{id}")
    public ResponseEntity<UserPrivacyResponse> privacy(@PathVariable UUID id) {
        return activeUserProjection(id, UserPrivacyResponse::from);
    }

    @GetMapping("/{id}/profile")
    public ResponseEntity<PublicProfileResponse> profile(@PathVariable UUID id) {
        return activeUserProjection(id, PublicProfileResponse::from);
    }

    /**
     * #135: messaging-service decide si alguien sin follow mutuo puede escribirle a este usuario.
     * Una cuenta inexistente, eliminada o suspendida responde el mismo 404, que messaging trata
     * como "no permite".
     */
    @GetMapping("/{id}/dm-preferences")
    public ResponseEntity<DmPreferencesResponse> dmPreferences(@PathVariable UUID id) {
        return activeUserProjection(id, DmPreferencesResponse::from);
    }

    /** #133: social-service pone la cuenta en revision al cumplirse el umbral de denuncias. */
    @PostMapping("/{id}/under-review")
    public ResponseEntity<Void> markUnderReview(@PathVariable UUID id) {
        try {
            userService.markUnderReview(id);
        } catch (UserNotFoundException notFound) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.noContent().build();
    }

    /** #56: social-service saca la cuenta de revision al resolver su caso de denuncias. */
    @PostMapping("/{id}/review-cleared")
    public ResponseEntity<Void> clearReview(@PathVariable UUID id) {
        try {
            userService.clearReview(id);
        } catch (UserNotFoundException notFound) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.noContent().build();
    }

    private <T> ResponseEntity<T> activeUserProjection(UUID id, Function<User, T> projection) {
        try {
            return ResponseEntity.ok(projection.apply(userService.activeUser(id)));
        } catch (UserNotFoundException | AccountSuspendedException ignored) {
            return ResponseEntity.notFound().build();
        }
    }
}
