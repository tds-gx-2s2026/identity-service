package com.udesax.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.exception.ImageStorageUnavailableException;
import com.udesax.identity_service.service.ImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MediaAcceptIntegrationTest {

    @LocalServerPort
    private int port;

    @MockitoBean
    private ImageStorage imageStorage;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        restClient = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void getMediaConAcceptImagenDevuelve404CuandoNoExiste() {
        String key = "0f8fad5b-d9cb-469f-a165-70867728950e.png";
        when(imageStorage.load(key)).thenThrow(new ImageNotFoundException("Imagen no encontrada"));

        HttpStatusCode status = restClient
                .get()
                .uri("/media/" + key)
                .header("Accept", "image/png")
                .exchange((req, res) -> res.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void getMediaConAcceptImagenDevuelve503CuandoStorageNoDisponible() {
        String key = "0f8fad5b-d9cb-469f-a165-70867728950e.png";
        when(imageStorage.load(key))
                .thenThrow(new ImageStorageUnavailableException(
                        "Almacenamiento de imágenes no disponible", new RuntimeException("S3 caido")));

        HttpStatusCode status = restClient
                .get()
                .uri("/media/" + key)
                .header("Accept", "image/png")
                .exchange((req, res) -> res.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
