package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidImageException;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.io.InputStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProfileImageServiceTest {
    @Mock UserService userService;
    @Mock UserRepository userRepository;
    @Mock ImageStorage storage;
    ImageContentValidator imageContentValidator;
    ProfileImageService service;
    User user;
    UUID userId;

    @BeforeEach void setUp() {
        imageContentValidator = new ImageContentValidator();
        service = new ProfileImageService(userService, userRepository, storage, imageContentValidator);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        when(userService.activeUser(userId)).thenReturn(user);
    }

    @Test void aceptaPngPorFirmaYReemplazaAvatarAnterior() throws Exception {
        user.setAvatarKey("old.png");
        byte[] png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        when(storage.store(any(InputStream.class), eq(5L * 1024 * 1024), eq("png")))
                .thenReturn("new.png");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateAvatar(userId,
                new MockMultipartFile("file", "malware.exe", "application/octet-stream", png));

        assertThat(result.getAvatarKey()).isEqualTo("new.png");
        verify(storage).delete("old.png");
    }

    @Test void rechazaContenidoQueNoEsJpgNiPng() {
        byte[] script = "<script>alert(1)</script>".getBytes();
        assertThatThrownBy(() -> service.updateAvatar(userId,
                new MockMultipartFile("file", "foto.png", "image/png", script)))
                .isInstanceOf(InvalidImageException.class);
        verifyNoInteractions(storage);
    }

    @Test void rechazaPngTruncadoAunqueTengaFirmaValida() {
        byte[] truncated = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0};
        assertThatThrownBy(() -> service.updateAvatar(userId,
                new MockMultipartFile("file", "foto.png", "image/png", truncated)))
                .isInstanceOf(InvalidImageException.class);
        verifyNoInteractions(storage);
    }

    @Test void eliminarAvatarVuelveAlDefault() {
        user.setAvatarKey("old.jpg");
        when(userRepository.save(user)).thenReturn(user);
        User result = service.deleteAvatar(userId);
        assertThat(result.getAvatarKey()).isNull();
        verify(storage).delete("old.jpg");
    }
}
