package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET =
            "test-secret-that-is-definitely-at-least-32-bytes-long-000000";

    private User sampleUser() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setUsername("@ana");
        user.setRole(Role.USER);
        return user;
    }

    @Test
    void generaTokenConLosClaimsEsperados() {
        JwtService jwtService = new JwtService(SECRET, 900_000L);
        User user = sampleUser();

        String token = jwtService.generateAccessToken(user);
        Claims claims = jwtService.parseAndValidate(token);

        assertThat(claims.getSubject()).isEqualTo(user.getId().toString());
        assertThat(claims.get("username", String.class)).isEqualTo("@ana");
        assertThat(claims.get("role", String.class)).isEqualTo("USER");
        assertThat(claims.getExpiration()).isAfter(claims.getIssuedAt());
    }

    @Test
    void rechazaTokenManipulado() {
        JwtService jwtService = new JwtService(SECRET, 900_000L);
        String token = jwtService.generateAccessToken(sampleUser());
        String tampered = token.substring(0, token.length() - 2)
                + (token.endsWith("a") ? "b" : "a");

        assertThatThrownBy(() -> jwtService.parseAndValidate(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rechazaTokenExpirado() {
        // expiración negativa => el token nace ya vencido
        JwtService jwtService = new JwtService(SECRET, -1_000L);
        String token = jwtService.generateAccessToken(sampleUser());

        assertThatThrownBy(() -> jwtService.parseAndValidate(token))
                .isInstanceOf(JwtException.class);
    }
}
