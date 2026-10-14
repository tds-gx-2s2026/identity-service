package com.udesax.identity_service.service;

import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * Contadores del detalle de usuario del Backoffice (#53/#160): seguidores desde
 * social-service y posts propios desde post-service, por rutas /internal con API key.
 *
 * <p>A diferencia de {@link SocialBlockClient}, este cliente no falla cerrado: un
 * contador no filtra nada sensible, asi que si un servicio no responde el detalle
 * se muestra igual y ese contador viaja en null ("No disponible" en el Backoffice).
 */
@Component
public class AdminUserCountsClient {

    private static final Logger log = LoggerFactory.getLogger(AdminUserCountsClient.class);

    private final RestTemplate restTemplate;

    @Value("${app.social-service.base-url}")
    private String socialServiceBaseUrl;

    @Value("${app.post-service.base-url}")
    private String postServiceBaseUrl;

    @Value("${internal.api-key}")
    private String internalApiKey;

    public AdminUserCountsClient(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    /** Follows ACCEPTED hacia el usuario, o null si social no respondio. */
    public Long followersCount(UUID userId) {
        return count(socialServiceBaseUrl + "/internal/users/" + userId + "/follow-counts", "followers");
    }

    /** Originales y respuestas sin borrar del usuario, o null si post no respondio. */
    public Long postsCount(UUID userId) {
        return count(postServiceBaseUrl + "/internal/users/" + userId + "/posts-count", "postsCount");
    }

    private Long count(String url, String field) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", internalApiKey);
        ResponseEntity<Map> response;
        try {
            response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
        } catch (RestClientException exception) {
            log.warn("No se pudo obtener {} desde {}: {}", field, url, exception.getMessage());
            return null;
        }
        Object value = response.getBody() == null ? null : response.getBody().get(field);
        if (value instanceof Number number && number.longValue() >= 0) {
            return number.longValue();
        }
        log.warn("Respuesta inesperada al pedir {} desde {}", field, url);
        return null;
    }
}
