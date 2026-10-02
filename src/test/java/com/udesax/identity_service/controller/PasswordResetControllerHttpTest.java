package com.udesax.identity_service.controller;

import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.service.PasswordResetService;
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
class PasswordResetControllerHttpTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PasswordResetService passwordResetService;

    @Test
    void postForgotPasswordEsPublicoYDevuelveOk() throws Exception {
        mockMvc.perform(post("/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                        {
                          "email": "ana@udesa.edu.ar"
                        }
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").exists());

        verify(passwordResetService).requestPasswordReset("ana@udesa.edu.ar");
    }

    @Test
    void postForgotPasswordAceptaUsername() throws Exception {
        mockMvc.perform(post("/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                        {
                          "identifier": "@ana"
                        }
                        """))
                .andExpect(status().isOk());
        verify(passwordResetService).requestPasswordReset("@ana");
    }

    @Test
    void postResetPasswordConPasswordsQueNoCoinciden_devuelveBadRequest() throws Exception {
        mockMvc.perform(post("/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                        {
                          "token": "un-token",
                          "newPassword": "Password123",
                          "confirmNewPassword": "Password456"
                        }
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void postResetPasswordConDatosValidos_devuelveOk() throws Exception {
        mockMvc.perform(post("/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                        {
                          "token": "un-token",
                          "newPassword": "Password123",
                          "confirmNewPassword": "Password123"
                        }
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").exists());

        verify(passwordResetService).resetPassword("un-token", "Password123");
    }
}
