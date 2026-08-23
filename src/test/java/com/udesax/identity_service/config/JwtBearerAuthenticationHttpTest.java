package com.udesax.identity_service.config;

import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AuthSession;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AuthSessionService;
import com.udesax.identity_service.service.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PrivateTestController.class)
@Import({
        SecurityConfig.class,
        AccessTokenValidationService.class,
        JwtBearerAuthenticationHttpTest.JwtTestConfiguration.class
})
class JwtBearerAuthenticationHttpTest {

    private static final String SECRET =
            "test-secret-that-is-definitely-at-least-32-bytes-long-000000";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AuthSessionService authSessionService;

    @Test
    void bearerValidoAutenticaConElUserIdDeSubject() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        User user = sampleUser(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(authSessionService.requireActive(sessionId, userId)).thenReturn(session(userId, sessionId));

        mockMvc.perform(get("/private")
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer " + jwtService.generateAccessToken(user, sessionId)))
                .andExpect(status().isOk())
                .andExpect(content().string(userId.toString()));
    }

    @Test
    void endpointPrivadoSinTokenDevuelveUnauthorized() throws Exception {
        mockMvc.perform(get("/private"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenConFirmaInvalidaDevuelveUnauthorized() throws Exception {
        String token = validToken(UUID.randomUUID());

        mockMvc.perform(get("/private")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token + "invalid"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenExpiradoDevuelveUnauthorized() throws Exception {
        Date now = new Date();
        String token = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("sid", UUID.randomUUID().toString())
                .claim("role", "USER")
                .issuedAt(new Date(now.getTime() - 2_000))
                .expiration(new Date(now.getTime() - 1_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/private")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenSinUserIdValidoEnSubjectDevuelveUnauthorized() throws Exception {
        String token = Jwts.builder()
                .subject("not-a-uuid")
                .claim("sid", UUID.randomUUID().toString())
                .claim("role", "USER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/private")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    private String validToken(UUID userId) {
        return jwtService.generateAccessToken(sampleUser(userId), UUID.randomUUID());
    }

    private User sampleUser(UUID userId) {
        User user = new User();
        user.setId(userId);
        user.setUsername("@ana");
        user.setRole(Role.USER);
        user.setStatus(AccountStatus.ACTIVE);
        return user;
    }

    private AuthSession session(UUID userId, UUID sessionId) {
        AuthSession session = new AuthSession();
        session.setId(sessionId);
        session.setUserId(userId);
        return session;
    }

    @Test
    void tokenLegacySinSidDevuelveUnauthorized() throws Exception {
        Date now = new Date();
        String token = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "USER")
                .issuedAt(now)
                .expiration(new Date(now.getTime() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/private")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @TestConfiguration
    static class JwtTestConfiguration {

        @Bean
        JwtService jwtService() {
            return new JwtService(SECRET, 900_000);
        }
    }
}

@RestController
class PrivateTestController {

    @GetMapping("/private")
    String privateEndpoint(Authentication authentication) {
        return authentication.getPrincipal().toString();
    }
}
