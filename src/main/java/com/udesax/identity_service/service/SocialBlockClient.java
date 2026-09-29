package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.BlockedIdsResponse;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Cliente hacia social-service, dueño del grafo de bloqueos.
 *
 * <p>Identity ya llamaba a social para aceptar follows pendientes al pasar una cuenta de privada
 * a publica (ver {@link UserService#updatePrivacy}), asi que esta flecha no es nueva. Lo que si es
 * nuevo es que ahora vive en un camino de lectura caliente (la busqueda de usuarios), por eso este
 * cliente falla cerrado ante cualquier problema: mostrar a alguien bloqueado en los resultados es
 * el error que esta clase existe para evitar, y es peor que devolver un 503.
 */
@Component
public class SocialBlockClient {

    private static final Logger log = LoggerFactory.getLogger(SocialBlockClient.class);

    private final RestTemplate restTemplate;

    @Value("${app.social-service.base-url}")
    private String socialServiceBaseUrl;

    @Value("${internal.api-key}")
    private String internalApiKey;

    public SocialBlockClient(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    /**
     * Trae el set bidireccional de bloqueos del viewer en una sola llamada, para que la busqueda
     * pueda excluirlos por SQL antes de paginar (un chequeo por resultado solo podria filtrar
     * despues del limite de pagina y devolveria paginas cortas).
     */
    public List<UUID> blockedIdsFor(UUID viewerId) {
        String url = socialServiceBaseUrl + "/internal/users/" + viewerId + "/blocked-ids";
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", internalApiKey);

        ResponseEntity<BlockedIdsResponse> response;
        try {
            response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), BlockedIdsResponse.class);
        } catch (RestClientException exception) {
            // Fail-closed: si social no responde no podemos garantizar que un
            // bloqueado no aparezca en la busqueda, y eso es peor que un 503.
            throw unavailable(exception);
        }

        // El chequeo de status code es un backstop, no camino real hoy: este
        // RestTemplate no tiene un ResponseErrorHandler propio, asi que el
        // DefaultResponseErrorHandler ya tira HttpClientErrorException /
        // HttpServerErrorException (subclases de RestClientException) ante
        // cualquier 4xx/5xx antes de que exchange() retorne. Se deja por si
        // el dia de mañana se instala un error handler distinto.
        if (!response.getStatusCode().is2xxSuccessful()
                || response.getBody() == null
                || response.getBody().blockedIds() == null) {
            // Mismo motivo que arriba: un cuerpo nulo o malformado no nos dice
            // quien esta bloqueado, asi que no podemos filtrar con confianza.
            throw unavailable(null);
        }

        if (response.getBody().truncated()) {
            // El cap de social es de 1000 ids: con truncated=true sabemos que
            // faltan bloqueos, y filtrar con el set parcial dejaria ver a los
            // bloqueados mas viejos. Mismo criterio que social caido: 503.
            log.warn("blocked-ids truncado para viewer {}: la busqueda falla cerrada", viewerId);
            throw unavailable(null);
        }
        return response.getBody().blockedIds();
    }

    private ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "Servicio social no disponible", cause);
    }
}
