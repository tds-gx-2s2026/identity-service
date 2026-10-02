package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidImageException;
import com.udesax.identity_service.repository.UserRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class ProfileImageServiceTest {
    @Mock
    UserService userService;

    @Mock
    UserRepository userRepository;

    @Mock
    ImageStorage storage;

    @Mock
    ImageCleanup imageCleanup;

    ProfileImageService service;
    User user;
    UUID userId;

    @BeforeEach
    void setUp() {
        service = new ProfileImageService(userService, userRepository, storage, imageCleanup);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        when(userService.activeUser(userId)).thenReturn(user);
    }

    @Test
    void aceptaPngPorFirmaYReemplazaAvatarAnterior() throws Exception {
        user.setAvatarKey("old.png");
        byte[] png = image("png");
        MockMultipartFile file = new MockMultipartFile("file", "malware.exe", "application/octet-stream", png);
        when(storage.store(any(InputStream.class), eq(file.getSize()), eq(5L * 1024 * 1024), eq("png")))
                .thenReturn("new.png");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateAvatar(userId, file);

        assertThat(result.getAvatarKey()).isEqualTo("new.png");
        verify(imageCleanup).deleteOnRollback("new.png");
        verify(imageCleanup).deleteAfterCommit("old.png");
        verify(storage, never()).delete(any());
    }

    @Test
    void aceptaJpegCompletoAunqueElMimeYLaExtensionNoSeanConfiables() throws Exception {
        byte[] jpeg = image("jpg");
        MockMultipartFile file = new MockMultipartFile("file", "archivo.bin", "application/octet-stream", jpeg);
        when(storage.store(any(InputStream.class), eq(file.getSize()), eq(10L * 1024 * 1024), eq("jpg")))
                .thenReturn("header.jpg");
        when(userRepository.save(user)).thenReturn(user);

        User result = service.updateHeader(userId, file);

        assertThat(result.getHeaderKey()).isEqualTo("header.jpg");
        verify(imageCleanup).deleteOnRollback("header.jpg");
    }

    @Test
    void rechazaPngTruncadoAunqueLaFirmaSeaValida() {
        byte[] truncated = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1};
        assertThatThrownBy(() ->
                        service.updateAvatar(userId, new MockMultipartFile("file", "foto.png", "image/png", truncated)))
                .isInstanceOf(InvalidImageException.class);
        verifyNoInteractions(storage, imageCleanup);
    }

    @Test
    void rechazaJpegSinEstructuraCompleta() {
        byte[] fake = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0x01, 0x02};
        assertThatThrownBy(() ->
                        service.updateAvatar(userId, new MockMultipartFile("file", "foto.jpg", "image/jpeg", fake)))
                .isInstanceOf(InvalidImageException.class);
        verifyNoInteractions(storage, imageCleanup);
    }

    @Test
    void rechazaContenidoQueNoEsJpgNiPng() {
        byte[] script = "<script>alert(1)</script>".getBytes();
        assertThatThrownBy(() ->
                        service.updateAvatar(userId, new MockMultipartFile("file", "foto.png", "image/png", script)))
                .isInstanceOf(InvalidImageException.class);
        verifyNoInteractions(storage, imageCleanup);
    }

    @Test
    void eliminarAvatarVuelveAlDefault() {
        user.setAvatarKey("old.jpg");
        when(userRepository.save(user)).thenReturn(user);
        User result = service.deleteAvatar(userId);
        assertThat(result.getAvatarKey()).isNull();
        verify(imageCleanup).deleteAfterCommit("old.jpg");
        verify(storage, never()).delete(any());
    }

    @Test
    void eliminarPortadaProgramaBorradoPostCommit() {
        user.setHeaderKey("old-header.jpg");
        when(userRepository.save(user)).thenReturn(user);
        User result = service.deleteHeader(userId);
        assertThat(result.getHeaderKey()).isNull();
        verify(imageCleanup).deleteAfterCommit("old-header.jpg");
        verify(storage, never()).delete(any());
    }

    @Test
    void siFallaSaveElNuevoQuedaProgramadoParaRollbackYElAnteriorNoSeBorra() throws Exception {
        user.setAvatarKey("old.png");
        byte[] png = image("png");
        MockMultipartFile file = new MockMultipartFile("file", "avatar.png", "image/png", png);
        when(storage.store(any(InputStream.class), eq(file.getSize()), eq(5L * 1024 * 1024), eq("png")))
                .thenReturn("new.png");
        when(userRepository.save(user)).thenThrow(new RuntimeException("Falla en base de datos"));

        assertThatThrownBy(() -> service.updateAvatar(userId, file)).isInstanceOf(RuntimeException.class);

        verify(imageCleanup).deleteOnRollback("new.png");
        verify(imageCleanup, never()).deleteAfterCommit(any());
        verify(storage, never()).delete(any());
    }

    @Test
    void registraBorradoEnRollbackAunqueFalleElCierreDelStream() throws Exception {
        byte[] png = image("png");
        org.springframework.web.multipart.MultipartFile file =
                mock(org.springframework.web.multipart.MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn((long) png.length);

        InputStream secondStream = new java.io.FilterInputStream(new java.io.ByteArrayInputStream(png)) {
            @Override
            public void close() throws java.io.IOException {
                throw new java.io.IOException("Falla al cerrar el stream");
            }
        };

        when(file.getInputStream())
                .thenReturn(new java.io.ByteArrayInputStream(png))
                .thenReturn(secondStream);

        when(storage.store(any(InputStream.class), eq((long) png.length), eq(5L * 1024 * 1024), eq("png")))
                .thenReturn("new.png");

        assertThatThrownBy(() -> service.updateAvatar(userId, file))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage("No se pudo procesar la imagen");

        verify(imageCleanup).deleteOnRollback("new.png");
    }

    @Test
    void aceptaAvatarDeExactamente5MiB() throws Exception {
        long fiveMib = 5L * 1024 * 1024;
        byte[] png = image("png");
        org.springframework.web.multipart.MultipartFile file =
                mock(org.springframework.web.multipart.MultipartFile.class);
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

    @Test
    void aceptaPortadaDeExactamente10MiB() throws Exception {
        long tenMib = 10L * 1024 * 1024;
        byte[] jpeg = image("jpg");
        org.springframework.web.multipart.MultipartFile file =
                mock(org.springframework.web.multipart.MultipartFile.class);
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
