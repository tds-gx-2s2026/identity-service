package com.udesax.identity_service.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

class RestClientConfigTest {

    @Test
    void configuresFiniteConnectAndReadTimeouts() {
        RestTemplate template = new RestClientConfig().restTemplate(1000L, 2000L);

        assertThat(template.getRequestFactory())
                .isInstanceOf(SimpleClientHttpRequestFactory.class);
        SimpleClientHttpRequestFactory factory =
                (SimpleClientHttpRequestFactory) template.getRequestFactory();
        assertThat(ReflectionTestUtils.getField(factory, "connectTimeout")).isEqualTo(1000);
        assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(2000);
    }
}
