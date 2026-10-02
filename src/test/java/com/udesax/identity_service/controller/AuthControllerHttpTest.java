package com.udesax.identity_service.controller;

import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerHttpTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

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

        verify(userService).register("ana@udesa.edu.ar", "Password123", "@ana", "Ana", true);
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
    void getVerifyEmailPermiteAbrirElEnlaceDesdeElNavegador() throws Exception {
        mockMvc.perform(get("/auth/verify-email").param("token", "token-vigente"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Email verificado correctamente")));

        verify(userService).verifyEmail("token-vigente");
    }

    @Test
    void getVerifyEmailConTokenInvalidoDevuelveBadRequestYHtmlLegible() throws Exception {
        org.mockito.Mockito.doThrow(new com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException())
                .when(userService)
                .verifyEmail("token-invalido");

        mockMvc.perform(get("/auth/verify-email").param("token", "token-invalido"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content()
                        .string(org.hamcrest.Matchers.containsString("El enlace no es válido o ya fue utilizado")));

        verify(userService).verifyEmail("token-invalido");
    }
}
