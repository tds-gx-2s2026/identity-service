package com.udesax.identity_service.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.udesax.identity_service.service.ImageStorage;
import com.udesax.identity_service.service.LocalImageStorage;
import com.udesax.identity_service.service.S3ImageStorage;
import java.lang.reflect.Field;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.services.s3.S3Client;

class ImageStorageConfigTest {

    private final ImageStorageConfig config = new ImageStorageConfig();

    @Test
    void porDefectoUsaStorageLocal() {
        ImageStorage storage = config.imageStorage("local", "./data/media", "", "identity/", "", "", "false");

        assertThat(storage).isInstanceOf(LocalImageStorage.class);
    }

    @Test
    void conS3CompletoCreaS3ImageStorage() {
        ImageStorage storage = config.imageStorage(
                "s3",
                "./data/media",
                "test-bucket",
                "identity/",
                "us-east-1",
                "https://s3.us-east-1.amazonaws.com",
                "false");

        assertThat(storage).isInstanceOf(S3ImageStorage.class);
        ((S3ImageStorage) storage).close();
    }

    @Test
    void conS3UsaLaCadenaDeCredencialesPorDefecto() throws Exception {
        ImageStorage storage = config.imageStorage(
                "s3",
                "./data/media",
                "test-bucket",
                "identity/",
                "us-east-1",
                "https://s3.us-east-1.amazonaws.com",
                "false");

        assertThat(storage).isInstanceOf(S3ImageStorage.class);
        Field field = S3ImageStorage.class.getDeclaredField("client");
        field.setAccessible(true);
        S3Client client = (S3Client) field.get(storage);

        try {
            assertThat(client.serviceClientConfiguration().credentialsProvider())
                    .isInstanceOf(DefaultCredentialsProvider.class);
        } finally {
            ((S3ImageStorage) storage).close();
        }
    }

    @Test
    void normalizaPrefijoConBarraFinal() {
        ImageStorageConfig.S3Settings settingsSinBarra =
                ImageStorageConfig.s3Settings("test-bucket", "custom/prefix", "us-east-1", null, "false");
        assertThat(settingsSinBarra.prefix()).isEqualTo("custom/prefix/");

        ImageStorageConfig.S3Settings settingsConBarra =
                ImageStorageConfig.s3Settings("test-bucket", "custom/prefix/", "us-east-1", null, "false");
        assertThat(settingsConBarra.prefix()).isEqualTo("custom/prefix/");
    }

    @ParameterizedTest(name = "{index}: {7} falla con {0}")
    @MethodSource("parametrosInvalidos")
    void fallaNombrandoLaVariable(
            String expectedVariable,
            String storage,
            String bucket,
            String prefix,
            String region,
            String endpoint,
            String pathStyle,
            String scenario) {

        assertThatThrownBy(
                        () -> config.imageStorage(storage, "./data/media", bucket, prefix, region, endpoint, pathStyle))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith(expectedVariable);
    }

    private static Stream<Arguments> parametrosInvalidos() {
        return Stream.of(
                Arguments.of(
                        "MEDIA_STORAGE", "gcs", "bucket", "identity/", "us-east-1", "", "false", "MEDIA_STORAGE=gcs"),
                Arguments.of("MEDIA_S3_BUCKET", "s3", "", "identity/", "us-east-1", "", "false", "bucket vacío"),
                Arguments.of("AWS_REGION", "s3", "bucket", "identity/", "", "", "false", "región vacía"),
                Arguments.of(
                        "MEDIA_S3_PREFIX",
                        "s3",
                        "bucket",
                        "/identity/",
                        "us-east-1",
                        "",
                        "false",
                        "prefijo /identity/"),
                Arguments.of("MEDIA_S3_PREFIX", "s3", "bucket", "a/../b", "us-east-1", "", "false", "prefijo a/../b"),
                Arguments.of(
                        "MEDIA_S3_ENDPOINT",
                        "s3",
                        "bucket",
                        "identity/",
                        "us-east-1",
                        "ftp://x",
                        "false",
                        "endpoint ftp://x"),
                Arguments.of(
                        "MEDIA_S3_FORCE_PATH_STYLE",
                        "s3",
                        "bucket",
                        "identity/",
                        "us-east-1",
                        "",
                        "si",
                        "path-style si"));
    }
}
