package com.udesax.identity_service.controller;

import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerHttpTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private UserService userService;

    @Test
    void postRegisterEsPublicoYDevuelveCreated() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "ana@udesa.edu.ar",
                                  "password": "Password123",
                                  "username": "@ana",
                                  "displayName": "Ana",
                                  "termsAccepted": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").exists());

        verify(userService).register(
                "ana@udesa.edu.ar", "Password123", "@ana", "Ana", true);
    }

    @Test
    void postRegisterSinAceptarTerminosDevuelveBadRequest() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "ana@udesa.edu.ar",
                                  "password": "Password123",
                                  "username": "@ana",
                                  "displayName": "Ana",
                                  "termsAccepted": false
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getVerifyEmailConTokenValidoVerificaLaCuentaYDevuelveHtmlVisible() throws Exception {
        mockMvc.perform(get("/auth/verify-email")
                        .param("token", "token-vigente"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/html;charset=UTF-8"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Email verificado correctamente")));

        verify(userService).verifyEmail("token-vigente");
    }

    @Test
    void getVerifyEmailConTokenInvalidoDevuelveElErrorCorrespondiente() throws Exception {
        doThrow(new EmailVerificationTokenNotFoundException())
                .when(userService).verifyEmail("token-invalido");

        mockMvc.perform(get("/auth/verify-email")
                        .param("token", "token-invalido"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("El token de verificación no es válido"));
    }

    @Test
    void getVerifyEmailConTokenVencidoSigueSiendoRechazado() throws Exception {
        doThrow(new EmailVerificationTokenExpiredException())
                .when(userService).verifyEmail("token-vencido");

        mockMvc.perform(get("/auth/verify-email")
                        .param("token", "token-vencido"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("El token de verificación expiró; solicitá uno nuevo"));
    }

    @Test
    void getVerifyEmailConTokenReutilizadoSigueSiendoRechazado() throws Exception {
        doThrow(new EmailVerificationTokenNotFoundException())
                .when(userService).verifyEmail("token-usado");

        mockMvc.perform(get("/auth/verify-email")
                        .param("token", "token-usado"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("El token de verificación no es válido"));
    }
}
