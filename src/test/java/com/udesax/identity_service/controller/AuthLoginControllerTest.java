package com.udesax.identity_service.controller;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.dto.LoginRequest;
import com.udesax.identity_service.dto.RefreshRequest;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.AuthService;
import com.udesax.identity_service.service.JwtService;
import com.udesax.identity_service.service.TokenPair;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthLoginControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void login_exitoso_devuelve200YTokens() throws Exception {
        when(authService.login("ana@udesa.edu.ar", "Password123"))
                .thenReturn(new TokenPair("access-jwt", "refresh-tok"));

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("ana@udesa.edu.ar", "Password123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-tok"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"));
    }

    @Test
    void login_credencialesInvalidas_devuelve401YMensajeGenerico() throws Exception {
        when(authService.login(anyString(), anyString()))
                .thenThrow(new InvalidCredentialsException());

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("ana@udesa.edu.ar", "mala"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Credenciales inválidas"));
    }

    @Test
    void login_cuentaSuspendida_devuelve403() throws Exception {
        when(authService.login(anyString(), anyString()))
                .thenThrow(new AccountSuspendedException());

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("ana@udesa.edu.ar", "Password123"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Cuenta suspendida"));
    }

    @Test
    void refresh_exitoso_devuelve200YTokens() throws Exception {
        when(authService.refresh("old-refresh"))
                .thenReturn(new TokenPair("nuevo-access", "nuevo-refresh"));

        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RefreshRequest("old-refresh"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("nuevo-access"));
    }
}
