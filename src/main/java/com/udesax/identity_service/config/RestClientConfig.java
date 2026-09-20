package com.udesax.identity_service.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

@Configuration
public class RestClientConfig {

    /**
     * RestTemplate con timeouts acotados. El default de Spring es "sin timeout":
     * un social-service colgado dejaria el hilo de la request esperando para
     * siempre, y el filtrado de busqueda no podria fallar cerrado con 503.
     */
    @Bean
    public RestTemplate restTemplate(
            @Value("${app.http-client.connect-timeout-ms:1000}") long connectTimeoutMs,
            @Value("${app.http-client.read-timeout-ms:2000}") long readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return new RestTemplate(factory);
    }
}
