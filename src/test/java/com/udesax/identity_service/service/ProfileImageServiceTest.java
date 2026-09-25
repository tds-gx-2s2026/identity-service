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
        MockMultipartFile file = new MockMultipartFile("file", "malware.exe", "application/octet-stream", png);
        when(storage.store(any(InputStream.class), eq(file.getSize()), eq(5L * 1024 * 1024), eq("png")))
                .thenReturn("new.png");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateAvatar(userId, file);

        assertThat(result.getAvatarKey()).isEqualTo("new.png");
        verify(storage).delete("old.png");
    }

    @Test void aceptaJpegCompletoAunqueElMimeYLaExtensionNoSeanConfiables() throws Exception {
        byte[] jpeg = image("jpg");
        MockMultipartFile file = new MockMultipartFile("file", "archivo.bin", "application/octet-stream", jpeg);
        when(storage.store(any(InputStream.class), eq(file.getSize()), eq(10L * 1024 * 1024), eq("jpg")))
                .thenReturn("header.jpg");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateHeader(userId, file);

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

    @Test void aceptaAvatarDeExactamente5MiB() throws Exception {
        long fiveMib = 5L * 1024 * 1024;
        byte[] png = image("png");
        org.springframework.web.multipart.MultipartFile file = mock(org.springframework.web.multipart.MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(fiveMib);
        when(file.getInputStream())
                .thenReturn(new java.io.ByteArrayInputStream(png))
                .thenReturn(new java.io.ByteArrayInputStream(png));
        when(storage.store(any(InputStream.class), eq(fiveMib), eq(fiveMib), eq("png")))
                .thenReturn("new.png");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateAvatar(userId, file);

        assertThat(result.getAvatarKey()).isEqualTo("new.png");
        verify(storage).store(any(InputStream.class), eq(fiveMib), eq(fiveMib), eq("png"));
    }

    @Test void aceptaPortadaDeExactamente10MiB() throws Exception {
        long tenMib = 10L * 1024 * 1024;
        byte[] jpeg = image("jpg");
        org.springframework.web.multipart.MultipartFile file = mock(org.springframework.web.multipart.MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(tenMib);
        when(file.getInputStream())
                .thenReturn(new java.io.ByteArrayInputStream(jpeg))
                .thenReturn(new java.io.ByteArrayInputStream(jpeg));
        when(storage.store(any(InputStream.class), eq(tenMib), eq(tenMib), eq("jpg")))
                .thenReturn("header.jpg");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateHeader(userId, file);

        assertThat(result.getHeaderKey()).isEqualTo("header.jpg");
        verify(storage).store(any(InputStream.class), eq(tenMib), eq(tenMib), eq("jpg"));
    }

    private byte[] image(String format) throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
}
