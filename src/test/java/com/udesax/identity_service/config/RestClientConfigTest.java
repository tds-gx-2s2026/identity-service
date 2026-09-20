package com.udesax.identity_service.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

class RestClientConfigTest {

    @Test
    void restTemplateHasBoundedTimeouts() {
        RestTemplate template = new RestClientConfig().restTemplate(1000L, 2000L);

        assertThat(template.getRequestFactory()).isInstanceOf(SimpleClientHttpRequestFactory.class);
        SimpleClientHttpRequestFactory factory =
                (SimpleClientHttpRequestFactory) template.getRequestFactory();
        // SimpleClientHttpRequestFactory (Spring Framework 7.0.8) guarda estos timeouts
        // como campos privados `int` en milisegundos, no como Duration: la sobrecarga
        // setConnectTimeout(Duration) solo convierte y asigna a un int internamente.
        assertThat(ReflectionTestUtils.getField(factory, "connectTimeout")).isEqualTo(1000);
        assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(2000);
    }
}
