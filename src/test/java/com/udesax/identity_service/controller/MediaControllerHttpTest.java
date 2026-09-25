package com.udesax.identity_service.controller;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AccountDeletionService;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.PasswordChangeService;
import com.udesax.identity_service.service.ProfileImageService;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({MediaController.class, UserController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class MediaControllerHttpTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ImageStorage imageStorage;

    @MockitoBean
    private AccessTokenValidationService accessTokenValidationService;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private AccountDeletionService accountDeletionService;

    @MockitoBean
    private PasswordChangeService passwordChangeService;

    @MockitoBean
    private ProfileImageService profileImageService;

    @Test
    void getMediaConKeyInexistenteResponde404ConError() throws Exception {
        when(imageStorage.load("missing.png"))
                .thenThrow(new ImageNotFoundException("Imagen no encontrada"));

        mockMvc.perform(get("/media/missing.png"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"image/png", "image/*", "application/json"})
    void getMediaInexistenteResponde404ConCualquierAccept(String acceptHeader) throws Exception {
        when(imageStorage.load("missing.png"))
                .thenThrow(new ImageNotFoundException("Imagen no encontrada"));

        var request = get("/media/missing.png");
        if (acceptHeader != null) {
            request.header("Accept", acceptHeader);
        }

        mockMvc.perform(request)
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }
}
