package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.ImageKeyCollisionException;
import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.exception.ImageStorageUnavailableException;
import com.udesax.identity_service.exception.InvalidImageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class S3ImageStorageTest {

    @Mock
    private S3Client s3Client;

    private S3ImageStorage storage;
    private final String bucket = "test-bucket";
    private final String prefix = "identity/";

    @BeforeEach
    void setUp() {
        storage = new S3ImageStorage(s3Client, bucket, prefix);
    }

    @Test
    void subeConKeyPrefijadaLargoContentTypeEIfNoneMatch() throws Exception {
        byte[] bytes = "png-content".getBytes(StandardCharsets.UTF_8);
        InputStream stream = new ByteArrayInputStream(bytes);

        String key = storage.store(stream, bytes.length, 1024 * 1024, "png");

        assertThat(key).doesNotContain("/");
        assertThat(ImageKeys.isValid(key)).isTrue();
        assertThat(key).endsWith(".png");

        ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(captor.capture(), any(RequestBody.class));

        PutObjectRequest request = captor.getValue();
        assertThat(request.bucket()).isEqualTo(bucket);
        assertThat(request.key()).isEqualTo(prefix + key);
        assertThat(request.contentLength()).isEqualTo((long) bytes.length);
        assertThat(request.contentType()).isEqualTo("image/png");
        assertThat(request.ifNoneMatch()).isEqualTo("*");
    }

    @Test
    void rechazaSinLlamarAS3SiElLargoSuperaElMaximo() {
        InputStream stream = new ByteArrayInputStream(new byte[100]);

        assertThatThrownBy(() -> storage.store(stream, 100, 50, "png"))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage("La imagen supera el tamaño permitido");

        verifyNoInteractions(s3Client);
    }

    @Test
    void traduce412AColision() {
        S3Exception exception412 = (S3Exception) S3Exception.builder()
                .statusCode(412)
                .message("Precondition Failed")
                .build();
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(exception412);

        byte[] bytes = new byte[10];
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(bytes), bytes.length, 100, "jpg"))
                .isInstanceOf(ImageKeyCollisionException.class);
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void traduce409ConditionalRequestConflictAColision() {
        AwsErrorDetails errorDetails = AwsErrorDetails.builder()
                .errorCode("ConditionalRequestConflict")
                .build();
        S3Exception exception409 = (S3Exception) S3Exception.builder()
                .statusCode(409)
                .awsErrorDetails(errorDetails)
                .message("Conditional conflict")
                .build();
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(exception409);

        byte[] bytes = new byte[10];
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(bytes), bytes.length, 100, "png"))
                .isInstanceOf(ImageKeyCollisionException.class);
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void traduceOtrosErroresDelSdkAStorageNoDisponible() {
        S3Exception s3Forbidden = (S3Exception) S3Exception.builder()
                .statusCode(403)
                .message("Access Denied")
                .build();
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(s3Forbidden);

        byte[] bytes = new byte[10];
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(bytes), bytes.length, 100, "png"))
                .isInstanceOf(ImageStorageUnavailableException.class)
                .hasMessage("Almacenamiento de imágenes no disponible");

        String validKey = UUID.randomUUID() + ".png";
        when(s3Client.getObject(any(GetObjectRequest.class))).thenThrow(s3Forbidden);
        assertThatThrownBy(() -> storage.load(validKey))
                .isInstanceOf(ImageStorageUnavailableException.class)
                .hasMessage("Almacenamiento de imágenes no disponible");

        doThrow(SdkClientException.create("Network error")).when(s3Client).deleteObject(any(DeleteObjectRequest.class));
        assertThatThrownBy(() -> storage.delete(validKey))
                .isInstanceOf(ImageStorageUnavailableException.class)
                .hasMessage("Almacenamiento de imágenes no disponible");
    }

    @ParameterizedTest
    @MethodSource("erroresDelCliente")
    void storeTraduceErroresDelClienteAStorageNoDisponible(SdkException exception) {
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(exception);

        byte[] bytes = new byte[10];
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(bytes), bytes.length, 100, "png"))
                .isInstanceOf(ImageStorageUnavailableException.class)
                .hasMessage("Almacenamiento de imágenes no disponible");
    }

    @ParameterizedTest
    @MethodSource("erroresDelCliente")
    void storeBorraLaKeyIntentadaSiFallaLaSubida(SdkException exception) {
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(exception);

        byte[] bytes = new byte[10];
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(bytes), bytes.length, 100, "png"))
                .isInstanceOf(ImageStorageUnavailableException.class);

        ArgumentCaptor<PutObjectRequest> put = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(put.capture(), any(RequestBody.class));
        ArgumentCaptor<DeleteObjectRequest> delete = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3Client).deleteObject(delete.capture());
        assertThat(delete.getValue().bucket()).isEqualTo(bucket);
        assertThat(delete.getValue().key()).isEqualTo(put.getValue().key());
        assertThat(delete.getValue().key()).startsWith(prefix);
    }

    @Test
    void siTambienFallaElBorradoSePropagaLaFallaDeLaSubida() {
        ApiCallTimeoutException timeout = ApiCallTimeoutException.create(1000L);
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(timeout);
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(SdkClientException.create("red"));

        byte[] bytes = new byte[10];
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(bytes), bytes.length, 100, "png"))
                .isInstanceOf(ImageStorageUnavailableException.class)
                .hasCause(timeout);
    }

    private static Stream<SdkException> erroresDelCliente() {
        return Stream.of(
                SdkClientException.create("red"),
                ApiCallTimeoutException.create(1000L)
        );
    }

    @Test
    void cargaComoInputStreamResourceExacto() throws Exception {
        String key = UUID.randomUUID() + ".png";
        byte[] expectedBytes = "test-image-data".getBytes(StandardCharsets.UTF_8);
        ResponseInputStream<GetObjectResponse> responseInputStream = new ResponseInputStream<>(
                GetObjectResponse.builder().build(),
                AbortableInputStream.create(new ByteArrayInputStream(expectedBytes))
        );
        when(s3Client.getObject(any(GetObjectRequest.class))).thenReturn(responseInputStream);

        Resource resource = storage.load(key);

        assertThat(resource.getClass()).isEqualTo(InputStreamResource.class);
        assertThat(resource.getInputStream().readAllBytes()).isEqualTo(expectedBytes);

        ArgumentCaptor<GetObjectRequest> captor = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(s3Client).getObject(captor.capture());
        assertThat(captor.getValue().bucket()).isEqualTo(bucket);
        assertThat(captor.getValue().key()).isEqualTo(prefix + key);
    }

    @Test
    void traduceNoSuchKeyAImagenNoEncontrada() {
        String key = UUID.randomUUID() + ".png";
        NoSuchKeyException noSuchKey = (NoSuchKeyException) NoSuchKeyException.builder()
                .statusCode(404)
                .message("The specified key does not exist.")
                .build();
        when(s3Client.getObject(any(GetObjectRequest.class))).thenThrow(noSuchKey);

        assertThatThrownBy(() -> storage.load(key))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");
    }

    @Test
    void keyInvalidaEnLoadEsImagenNoEncontradaSinLlamarAS3() {
        assertThatThrownBy(() -> storage.load("invalid-key"))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");

        assertThatThrownBy(() -> storage.load("../photo.png"))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");

        assertThatThrownBy(() -> storage.load(null))
                .isInstanceOf(ImageNotFoundException.class)
                .hasMessage("Imagen no encontrada");

        verifyNoInteractions(s3Client);
    }

    @Test
    void borraConKeyPrefijada() {
        String key = UUID.randomUUID() + ".png";
        storage.delete(key);

        ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3Client).deleteObject(captor.capture());
        assertThat(captor.getValue().bucket()).isEqualTo(bucket);
        assertThat(captor.getValue().key()).isEqualTo(prefix + key);
    }

    @Test
    void deleteConNullNoLlamaAS3() {
        storage.delete(null);
        verifyNoInteractions(s3Client);
    }

    @Test
    void deleteConKeyInvalidaRechaza() {
        assertThatThrownBy(() -> storage.delete("invalid-key"))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage("Ruta de imagen inválida");

        assertThatThrownBy(() -> storage.delete("../photo.jpg"))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage("Ruta de imagen inválida");

        verifyNoInteractions(s3Client);
    }

    @Test
    void closeCierraElCliente() {
        storage.close();
        verify(s3Client).close();
    }
}
