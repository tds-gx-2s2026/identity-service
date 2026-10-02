package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.ImageKeyCollisionException;
import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.exception.ImageStorageUnavailableException;
import com.udesax.identity_service.exception.InvalidImageException;
import java.io.IOException;
import java.io.InputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class S3ImageStorage implements ImageStorage, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(S3ImageStorage.class);

    private final S3Client client;
    private final String bucket;
    private final String prefix;

    public S3ImageStorage(S3Client client, String bucket, String prefix) {
        this.client = client;
        this.bucket = bucket;
        this.prefix = prefix;
    }

    @Override
    public String store(InputStream stream, long contentLength, long maxBytes, String extension) throws IOException {
        if (contentLength > maxBytes) {
            throw new InvalidImageException("La imagen supera el tamaño permitido");
        }

        String key = ImageKeys.newKey(extension);
        String s3Key = prefix + key;
        String contentType = ImageKeys.contentType(key);

        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(s3Key)
                .contentType(contentType)
                .contentLength(contentLength)
                .ifNoneMatch("*")
                .build();

        try {
            client.putObject(request, RequestBody.fromInputStream(stream, contentLength));
        } catch (S3Exception exception) {
            if (isCollision(exception)) {
                // El objeto que ya existe no es de esta subida: no se toca (D6).
                throw new ImageKeyCollisionException("Colisión de clave de imagen en S3", exception);
            }
            deleteAfterFailedUpload(s3Key);
            throw new ImageStorageUnavailableException("Almacenamiento de imágenes no disponible", exception);
        } catch (SdkException exception) {
            deleteAfterFailedUpload(s3Key);
            throw new ImageStorageUnavailableException("Almacenamiento de imágenes no disponible", exception);
        }

        return key;
    }

    /**
     * Un timeout o un error de red pueden llegar después de que S3 guardó el objeto. Como la key
     * nunca se devuelve, nadie más podría borrarlo: se intenta acá. Si el borrado también falla,
     * se registra y se propaga la falla original de la subida.
     */
    private void deleteAfterFailedUpload(String s3Key) {
        try {
            client.deleteObject(
                    DeleteObjectRequest.builder().bucket(bucket).key(s3Key).build());
        } catch (SdkException exception) {
            log.warn(
                    "Falla al eliminar imagen {} tras una subida fallida: {}",
                    s3Key,
                    exception.getMessage(),
                    exception);
        }
    }

    @Override
    public Resource load(String key) {
        if (!ImageKeys.isValid(key)) {
            throw new ImageNotFoundException("Imagen no encontrada");
        }

        String s3Key = prefix + key;
        GetObjectRequest request =
                GetObjectRequest.builder().bucket(bucket).key(s3Key).build();

        try {
            ResponseInputStream<GetObjectResponse> response = client.getObject(request);
            return new InputStreamResource(response);
        } catch (NoSuchKeyException exception) {
            throw new ImageNotFoundException("Imagen no encontrada");
        } catch (SdkException exception) {
            throw new ImageStorageUnavailableException("Almacenamiento de imágenes no disponible", exception);
        }
    }

    @Override
    public void delete(String key) {
        if (key == null) {
            return;
        }
        if (!ImageKeys.isValid(key)) {
            throw new InvalidImageException("Ruta de imagen inválida");
        }

        String s3Key = prefix + key;
        DeleteObjectRequest request =
                DeleteObjectRequest.builder().bucket(bucket).key(s3Key).build();

        try {
            client.deleteObject(request);
        } catch (SdkException exception) {
            throw new ImageStorageUnavailableException("Almacenamiento de imágenes no disponible", exception);
        }
    }

    @Override
    public void close() {
        client.close();
    }

    private boolean isCollision(S3Exception exception) {
        if (exception.statusCode() == 412) {
            return true;
        }
        if (exception.statusCode() == 409) {
            if (exception.awsErrorDetails() != null
                    && "ConditionalRequestConflict"
                            .equals(exception.awsErrorDetails().errorCode())) {
                return true;
            }
        }
        return false;
    }
}
