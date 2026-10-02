package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.UserSearchPage;
import com.udesax.identity_service.service.UserSearchService;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
public class UserSearchController {

    private final UserSearchService userSearchService;

    public UserSearchController(UserSearchService userSearchService) {
        this.userSearchService = userSearchService;
    }

    @GetMapping("/search")
    public UserSearchPage search(
            Authentication authentication,
            @RequestParam("q") String q,
            @RequestParam(value = "cursor", required = false) String cursor) {
        // El viewer sale del principal autenticado, nunca de un parametro: si el
        // cliente lo eligiera, podria ver los resultados sin sus propios bloqueos.
        // JwtAuthenticationFilter deja el UUID de AuthenticatedSession.sub() como
        // principal (mismo patron que UserController.userId), asi que el cast es
        // directo y evita el ida y vuelta por String de getName()/fromString.
        UUID viewerId = (UUID) authentication.getPrincipal();
        return userSearchService.search(viewerId, q, cursor);
    }
}
