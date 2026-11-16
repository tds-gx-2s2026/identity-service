package com.udesax.identity_service.service;

import io.opentelemetry.context.Context;
import jakarta.annotation.PreDestroy;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

/**
 * Contadores del detalle de usuario del Backoffice (#53/#160): seguidores desde
 * social-service y posts propios desde post-service, por rutas /internal con API key.
 *
 * <p>A diferencia de {@link SocialBlockClient}, este cliente no falla cerrado: un
 * contador no filtra nada sensible, asi que si un servicio no responde el detalle
 * se muestra igual y ese contador viaja en null ("No disponible" en el Backoffice).
 *
 * <p>Los dos contadores se piden en paralelo para que una caida de social y post
 * no sume los dos timeouts. El pool es propio y acotado; si se llena, se piden en serie.
 */
@Component
public class AdminUserCountsClient {

    private static final Logger log = LoggerFactory.getLogger(AdminUserCountsClient.class);

    private final RestTemplate restTemplate;
    private final Executor executor;
    private final ThreadPoolTaskExecutor ownedExecutor;

    @Value("${app.social-service.base-url}")
    private String socialServiceBaseUrl;

    @Value("${app.post-service.base-url}")
    private String postServiceBaseUrl;

    @Value("${internal.api-key}")
    private String internalApiKey;

    @Autowired
    public AdminUserCountsClient(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
        this.ownedExecutor = new ThreadPoolTaskExecutor();
        ownedExecutor.setCorePoolSize(2);
        ownedExecutor.setMaxPoolSize(8);
        // Sin fila: el pool solo pasa del core cuando la fila se llena, y con fila
        // los pedidos esperarian timeouts ajenos. Asi crece hasta 8 y despues rechaza.
        ownedExecutor.setQueueCapacity(0);
        ownedExecutor.setThreadNamePrefix("admin-counts-");
        ownedExecutor.initialize();
        this.executor = ownedExecutor;
    }

    AdminUserCountsClient(RestTemplate restTemplate, Executor executor) {
        this.restTemplate = restTemplate;
        this.executor = executor;
        this.ownedExecutor = null;
    }

    @PreDestroy
    void shutdown() {
        if (ownedExecutor != null) {
            ownedExecutor.shutdown();
        }
    }

    /** Seguidores y posts en paralelo; cada uno en null si su servicio no respondio. */
    public UserActivityCounts counts(UUID userId) {
        CompletableFuture<Long> followers;
        try {
            followers = CompletableFuture.supplyAsync(
                    Context.current().wrapSupplier(() -> followersCount(userId)), executor);
        } catch (RejectedExecutionException saturated) {
            return new UserActivityCounts(followersCount(userId), postsCount(userId));
        }
        Long posts = postsCount(userId);
        return new UserActivityCounts(join(followers), posts);
    }

    /** Follows ACCEPTED hacia el usuario, o null si social no respondio. */
    public Long followersCount(UUID userId) {
        return count(socialServiceBaseUrl + "/internal/users/" + userId + "/follow-counts", "followers");
    }

    /** Originales y respuestas sin borrar del usuario, o null si post no respondio. */
    public Long postsCount(UUID userId) {
        return count(postServiceBaseUrl + "/internal/users/" + userId + "/posts-count", "postsCount");
    }

    private Long join(CompletableFuture<Long> future) {
        try {
            return future.join();
        } catch (CompletionException unexpected) {
            log.warn(
                    "No se pudo obtener followers: {}",
                    unexpected.getCause().getClass().getSimpleName());
            return null;
        }
    }

    private Long count(String url, String field) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", internalApiKey);
        ResponseEntity<Map> response;
        try {
            response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
        } catch (RestClientResponseException exception) {
            // Solo el status: el mensaje de la excepcion incluye el cuerpo de la respuesta.
            log.warn(
                    "No se pudo obtener {} desde {}: status {}",
                    field,
                    url,
                    exception.getStatusCode().value());
            return null;
        } catch (RestClientException exception) {
            log.warn(
                    "No se pudo obtener {} desde {}: {}",
                    field,
                    url,
                    exception.getClass().getSimpleName());
            return null;
        }
        Object value = response.getBody() == null ? null : response.getBody().get(field);
        // Solo enteros: un 3.7 no se redondea a 3, se descarta.
        if ((value instanceof Integer || value instanceof Long) && ((Number) value).longValue() >= 0) {
            return ((Number) value).longValue();
        }
        log.warn("Respuesta inesperada al pedir {} desde {}", field, url);
        return null;
    }
}
