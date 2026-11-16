package com.udesax.identity_service.service;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

/**
 * Handles propagation of user deletion to social, post and messaging services.
 * Captures exceptions per destination to ensure one service's failure
 * doesn't prevent notification to other services.
 * Each successful propagation marks a timestamp in its own transaction via DeletionPropagationMarker.
 */
@Service
@RequiredArgsConstructor
public class DeletionPropagationService {

    private static final Logger logger = LoggerFactory.getLogger(DeletionPropagationService.class);

    private final RestTemplate restTemplate;
    private final DeletionPropagationMarker propagationMarker;

    @Value("${app.social-service.base-url}")
    private String socialServiceBaseUrl;

    @Value("${app.post-service.base-url}")
    private String postServiceBaseUrl;

    @Value("${app.messaging-service.base-url}")
    private String messagingServiceBaseUrl;

    @Value("${internal.api-key}")
    private String internalApiKey;

    /**
     * Propagate user deletion to social and post services.
     * Calls are made sequentially, but each failure is independent.
     * No exception escapes to the caller.
     *
     * @param userId the ID of the deleted user
     */
    public void propagateDeletion(UUID userId) {
        propagateToSocial(userId);
        propagateToPost(userId);
        propagateToMessaging(userId);
    }

    /**
     * Propagate deletion to social service and mark successful propagation.
     * Swallows exceptions to prevent one service's failure from affecting others.
     * Public to allow the reconciliation service to call it independently for retries.
     */
    public void propagateToSocial(UUID userId) {
        try {
            String url = socialServiceBaseUrl + "/internal/users/" + userId + "/deleted";
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Internal-Api-Key", internalApiKey);
            restTemplate.postForEntity(url, new HttpEntity<>(headers), Void.class);
            propagationMarker.markSocialPropagated(userId);
        } catch (Exception e) {
            logger.warn("Failed to propagate user deletion to social service for user {}", userId, e);
        }
    }

    /**
     * Propagate deletion to post service and mark successful propagation.
     * Swallows exceptions to prevent one service's failure from affecting others.
     * Public to allow the reconciliation service to call it independently for retries.
     */
    public void propagateToPost(UUID userId) {
        try {
            String url = postServiceBaseUrl + "/internal/users/" + userId + "/deleted";
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Internal-Api-Key", internalApiKey);
            restTemplate.postForEntity(url, new HttpEntity<>(headers), Void.class);
            propagationMarker.markPostPropagated(userId);
        } catch (Exception e) {
            logger.warn("Failed to propagate user deletion to post service for user {}", userId, e);
        }
    }

    /**
     * Propagate deletion to messaging service (udesa-x#135), which deletes every message of the user.
     * Swallows exceptions like the other destinations; the reconciliation sweep retries it.
     */
    public void propagateToMessaging(UUID userId) {
        try {
            String url = messagingServiceBaseUrl + "/internal/users/" + userId + "/deleted";
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Internal-Api-Key", internalApiKey);
            restTemplate.postForEntity(url, new HttpEntity<>(headers), Void.class);
            propagationMarker.markMessagingPropagated(userId);
        } catch (Exception e) {
            logger.warn("Failed to propagate user deletion to messaging service for user {}", userId, e);
        }
    }
}
