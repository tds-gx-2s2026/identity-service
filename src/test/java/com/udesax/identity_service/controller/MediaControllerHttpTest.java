package com.udesax.identity_service.controller;

import com.udesax.identity_service.config.SecurityConfig;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.exception.ImageKeyCollisionException;
import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.exception.ImageStorageUnavailableException;
import com.udesax.identity_service.service.AccessTokenValidationService;
import com.udesax.identity_service.service.AccountDeletionService;
import com.udesax.identity_service.service.AuthenticatedSession;
import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.PasswordChangeService;
import com.udesax.identity_service.service.PrivacyChangeService;
import com.udesax.identity_service.service.ProfileImageService;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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

    @MockitoBean
    private PrivacyChangeService privacyChangeService;

    @Test
    void getMediaConKeyInexistenteResponde404ConError() throws Exception {
        when(imageStorage.load("missing.png"))
                .thenThrow(new ImageNotFoundException("Imagen no encontrada"));

        mockMvc.perform(get("/media/missing.png"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    void getMediaConStorageNoDisponibleResponde503ConError() throws Exception {
        when(imageStorage.load("failing.png"))
                .thenThrow(new ImageStorageUnavailableException(
                        "Almacenamiento de imágenes no disponible", new RuntimeException("S3 down")));

        mockMvc.perform(get("/media/failing.png"))
                .andExpect(status().isServiceUnavailable())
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

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"image/png", "image/*", "application/json"})
    void getMediaConStorageNoDisponibleResponde503ConCualquierAccept(String acceptHeader) throws Exception {
        when(imageStorage.load("failing.png"))
                .thenThrow(new ImageStorageUnavailableException(
                        "Almacenamiento de imágenes no disponible", new RuntimeException("S3 down")));

        var request = get("/media/failing.png");
        if (acceptHeader != null) {
            request.header("Accept", acceptHeader);
        }

        mockMvc.perform(request)
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(""));
    }

    @Test
    void getMediaConColisionResponde503() throws Exception {
        when(imageStorage.load("collision.png"))
                .thenThrow(new ImageKeyCollisionException("Colisión"));

        mockMvc.perform(get("/media/collision.png"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(""));
    }

    @Test
    void subirAvatarConColisionResponde503ConError() throws Exception {
        UUID userId = UUID.randomUUID();
        when(accessTokenValidationService.validate("valid-token"))
                .thenReturn(new AuthenticatedSession(userId, Role.USER, UUID.randomUUID()));

        MockMultipartFile file = new MockMultipartFile(
                "file", "avatar.png", "image/png", new byte[]{1, 2, 3});

        when(profileImageService.updateAvatar(eq(userId), any(MultipartFile.class)))
                .thenThrow(new ImageKeyCollisionException());

        mockMvc.perform(multipart(HttpMethod.PUT, "/users/me/avatar")
                        .file(file)
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("Almacenamiento de imágenes no disponible"));
    }
}
