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
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.util.UUID;

import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProfileImageServiceTest {
    @Mock UserService userService;
    @Mock UserRepository userRepository;
    @Mock ImageStorage storage;
    ProfileImageService service;
    User user;
    UUID userId;

    @BeforeEach void setUp() {
        service = new ProfileImageService(userService, userRepository, storage);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        when(userService.activeUser(userId)).thenReturn(user);
    }

    @Test void aceptaPngPorFirmaYReemplazaAvatarAnterior() throws Exception {
        user.setAvatarKey("old.png");
        byte[] png = image("png");
        when(storage.store(any(InputStream.class), eq(5L * 1024 * 1024), eq("png")))
                .thenReturn("new.png");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateAvatar(userId,
                new MockMultipartFile("file", "malware.exe", "application/octet-stream", png));

        assertThat(result.getAvatarKey()).isEqualTo("new.png");
        verify(storage).delete("old.png");
    }

    @Test void aceptaJpegCompletoAunqueElMimeYLaExtensionNoSeanConfiables() throws Exception {
        byte[] jpeg = image("jpg");
        when(storage.store(any(InputStream.class), eq(10L * 1024 * 1024), eq("jpg")))
                .thenReturn("header.jpg");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateHeader(userId,
                new MockMultipartFile("file", "archivo.bin", "application/octet-stream", jpeg));

        assertThat(result.getHeaderKey()).isEqualTo("header.jpg");
    }

    @Test void rechazaPngTruncadoAunqueLaFirmaSeaValida() {
        byte[] truncated = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1};
        assertThatThrownBy(() -> service.updateAvatar(userId,
                new MockMultipartFile("file", "foto.png", "image/png", truncated)))
                .isInstanceOf(InvalidImageException.class);
        verifyNoInteractions(storage);
    }

    @Test void rechazaJpegSinEstructuraCompleta() {
        byte[] fake = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0x01, 0x02};
        assertThatThrownBy(() -> service.updateAvatar(userId,
                new MockMultipartFile("file", "foto.jpg", "image/jpeg", fake)))
                .isInstanceOf(InvalidImageException.class);
        verifyNoInteractions(storage);
    }

    @Test void rechazaContenidoQueNoEsJpgNiPng() {
        byte[] script = "<script>alert(1)</script>".getBytes();
        assertThatThrownBy(() -> service.updateAvatar(userId,
                new MockMultipartFile("file", "foto.png", "image/png", script)))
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

    private byte[] image(String format) throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
}
