package com.udesax.identity_service.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeletionPropagationServiceTest {

    @Mock
    private RestTemplate restTemplate;

    @Mock
    private DeletionPropagationMarker propagationMarker;

    @InjectMocks
    private DeletionPropagationService deletionPropagationService;

    @Test
    void propagateDeletionCallsSocialAndPostServices() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String socialBaseUrl = "http://localhost:8001";
        String postBaseUrl = "http://localhost:3000";
        String apiKey = "test-key";
        ReflectionTestUtils.setField(deletionPropagationService, "socialServiceBaseUrl", socialBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "postServiceBaseUrl", postBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "internalApiKey", apiKey);

        when(restTemplate.postForEntity(any(String.class), any(HttpEntity.class), eq(Void.class)))
                .thenReturn(ResponseEntity.ok(null));

        // Act
        deletionPropagationService.propagateDeletion(userId);

        // Assert: Both endpoints were called
        verify(restTemplate, times(2)).postForEntity(any(String.class), any(HttpEntity.class), eq(Void.class));
        verify(propagationMarker).markSocialPropagated(userId);
        verify(propagationMarker).markPostPropagated(userId);
    }

    @Test
    void propagateDeletionIncludesCorrectHeadersAndUrl() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String socialBaseUrl = "http://localhost:8001";
        String postBaseUrl = "http://localhost:3000";
        String apiKey = "test-key";
        ReflectionTestUtils.setField(deletionPropagationService, "socialServiceBaseUrl", socialBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "postServiceBaseUrl", postBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "internalApiKey", apiKey);

        when(restTemplate.postForEntity(any(String.class), any(HttpEntity.class), eq(Void.class)))
                .thenReturn(ResponseEntity.ok(null));

        // Act
        deletionPropagationService.propagateDeletion(userId);

        // Assert: Verify URLs include the userId
        ArgumentCaptor<String> urlCaptor = ArgumentCaptor.forClass(String.class);
        verify(restTemplate, times(2)).postForEntity(urlCaptor.capture(), any(HttpEntity.class), eq(Void.class));
        assertThat(urlCaptor.getAllValues()).contains(
                socialBaseUrl + "/internal/users/" + userId + "/deleted",
                postBaseUrl + "/internal/users/" + userId + "/deleted"
        );

        // Verify headers include X-Internal-Api-Key
        ArgumentCaptor<HttpEntity<?>> entityCaptor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate, times(2)).postForEntity(any(String.class), entityCaptor.capture(), eq(Void.class));
        for (HttpEntity<?> entity : entityCaptor.getAllValues()) {
            assertThat(entity.getHeaders().get("X-Internal-Api-Key")).contains(apiKey);
        }
    }

    @Test
    void failedSocialPropagationDoesNotPreventsPostPropagation() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String socialBaseUrl = "http://localhost:8001";
        String postBaseUrl = "http://localhost:3000";
        String apiKey = "test-key";
        ReflectionTestUtils.setField(deletionPropagationService, "socialServiceBaseUrl", socialBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "postServiceBaseUrl", postBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "internalApiKey", apiKey);

        when(restTemplate.postForEntity(
                eq(socialBaseUrl + "/internal/users/" + userId + "/deleted"),
                any(HttpEntity.class),
                eq(Void.class)
        )).thenThrow(new RuntimeException("Service unavailable"));

        when(restTemplate.postForEntity(
                eq(postBaseUrl + "/internal/users/" + userId + "/deleted"),
                any(HttpEntity.class),
                eq(Void.class)
        )).thenReturn(ResponseEntity.ok(null));

        // Act: Should not throw
        deletionPropagationService.propagateDeletion(userId);

        // Assert: Both endpoints were attempted, post was marked despite social failure
        verify(restTemplate, times(2)).postForEntity(any(String.class), any(HttpEntity.class), eq(Void.class));
        verify(propagationMarker).markPostPropagated(userId);
    }

    @Test
    void failedPostPropagationDoesNotThrow() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String socialBaseUrl = "http://localhost:8001";
        String postBaseUrl = "http://localhost:3000";
        String apiKey = "test-key";
        ReflectionTestUtils.setField(deletionPropagationService, "socialServiceBaseUrl", socialBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "postServiceBaseUrl", postBaseUrl);
        ReflectionTestUtils.setField(deletionPropagationService, "internalApiKey", apiKey);

        when(restTemplate.postForEntity(any(String.class), any(HttpEntity.class), eq(Void.class)))
                .thenReturn(ResponseEntity.ok(null))
                .thenThrow(new RuntimeException("Post service down"));

        // Act: Should not throw
        deletionPropagationService.propagateDeletion(userId);

        // Assert: Exception was caught, post failure did not propagate
        verify(restTemplate, times(2)).postForEntity(any(String.class), any(HttpEntity.class), eq(Void.class));
        verify(propagationMarker).markSocialPropagated(userId);
    }
}
