package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class AdminUserCountsClientTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final String FOLLOW_COUNTS_URL = "http://social:8001/internal/users/" + USER_ID + "/follow-counts";
    private static final String POSTS_COUNT_URL = "http://post:3000/internal/users/" + USER_ID + "/posts-count";

    @Mock
    RestTemplate restTemplate;

    AdminUserCountsClient client;

    @BeforeEach
    void setUp() {
        client = new AdminUserCountsClient(restTemplate);
        ReflectionTestUtils.setField(client, "socialServiceBaseUrl", "http://social:8001");
        ReflectionTestUtils.setField(client, "postServiceBaseUrl", "http://post:3000");
        ReflectionTestUtils.setField(client, "internalApiKey", "test-key");
    }

    @Test
    void pideLosSeguidoresASocialConLaApiKeyInterna() {
        when(restTemplate.exchange(eq(FOLLOW_COUNTS_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("followers", 7, "following", 3)));

        assertThat(client.followersCount(USER_ID)).isEqualTo(7L);

        ArgumentCaptor<HttpEntity> request = ArgumentCaptor.forClass(HttpEntity.class);
        Mockito.verify(restTemplate)
                .exchange(eq(FOLLOW_COUNTS_URL), eq(HttpMethod.GET), request.capture(), eq(Map.class));
        assertThat(request.getValue().getHeaders().getFirst("X-Internal-Api-Key"))
                .isEqualTo("test-key");
    }

    @Test
    void pideLaCantidadDePostsAPost() {
        when(restTemplate.exchange(eq(POSTS_COUNT_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("postsCount", 12)));

        assertThat(client.postsCount(USER_ID)).isEqualTo(12L);
    }

    @Test
    void siSocialNoRespondeElContadorQuedaEnNull() {
        when(restTemplate.exchange(eq(FOLLOW_COUNTS_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenThrow(new ResourceAccessException("timeout"));

        assertThat(client.followersCount(USER_ID)).isNull();
    }

    @Test
    void siPostRespondeConErrorElContadorQuedaEnNull() {
        when(restTemplate.exchange(eq(POSTS_COUNT_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenThrow(HttpServerErrorException.create(
                        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "down", null, null, null));

        assertThat(client.postsCount(USER_ID)).isNull();
    }

    @Test
    void unCuerpoVacioOMalformadoTambienQuedaEnNull() {
        when(restTemplate.exchange(eq(FOLLOW_COUNTS_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(null));
        when(restTemplate.exchange(eq(POSTS_COUNT_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("postsCount", "doce")));

        assertThat(client.followersCount(USER_ID)).isNull();
        assertThat(client.postsCount(USER_ID)).isNull();
    }

    @Test
    void unContadorNegativoSeDescarta() {
        when(restTemplate.exchange(eq(FOLLOW_COUNTS_URL), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("followers", -1)));

        assertThat(client.followersCount(USER_ID)).isNull();
    }
}
