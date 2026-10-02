package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

@Service
@RequiredArgsConstructor
public class PrivacyPropagationService {

    private static final Logger logger = LoggerFactory.getLogger(PrivacyPropagationService.class);

    private final RestTemplate restTemplate;
    private final UserRepository userRepository;
    private final PrivacyPropagationMarker propagationMarker;

    @Value("${app.social-service.base-url}")
    private String socialServiceBaseUrl;

    @Value("${internal.api-key}")
    private String internalApiKey;

    /**
     * No lanza excepciones. Relee, llama a Social y limpia la marca sólo con 2xx.
     */
    public void acceptPendingFollows(UUID userId) {
        Optional<User> optionalUser = userRepository.findById(userId);
        if (optionalUser.isEmpty()) {
            return;
        }

        User user = optionalUser.get();
        if (user.getStatus() != AccountStatus.ACTIVE
                || user.isPrivate()
                || user.getPendingFollowsSyncRequestedAt() == null) {
            return;
        }

        Instant requestedAt = user.getPendingFollowsSyncRequestedAt();

        try {
            String url = socialServiceBaseUrl + "/internal/users/" + userId + "/accept-pending-follows";
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Internal-Api-Key", internalApiKey);
            HttpEntity<Void> requestEntity = new HttpEntity<>(headers);

            ResponseEntity<Void> response = restTemplate.postForEntity(url, requestEntity, Void.class);
            if (response != null && response.getStatusCode().is2xxSuccessful()) {
                propagationMarker.clearPendingFollowsSync(userId, requestedAt);
            } else {
                logger.warn(
                        "Failed to accept pending follows in social service for user {}: status {}",
                        userId,
                        response != null ? response.getStatusCode() : "null");
            }
        } catch (Exception e) {
            logger.warn("Failed to accept pending follows in social service for user {}", userId, e);
        }
    }
}
