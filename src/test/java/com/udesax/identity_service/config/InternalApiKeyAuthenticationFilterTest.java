package com.udesax.identity_service.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

class InternalApiKeyAuthenticationFilterTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void autenticaUnaKeyValidaComoServicio() throws Exception {
        InternalApiKeyAuthenticationFilter filter =
                new InternalApiKeyAuthenticationFilter("service-secret");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/internal/users/profiles");
        request.addHeader(InternalApiKeyAuthenticationFilter.HEADER_NAME, "service-secret");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(Object::toString)
                .containsExactly("ROLE_SERVICE");
    }

    @Test
    void rechazaKeyAusenteInvalidaOConfiguracionVacia() throws Exception {
        for (String configuredKey : new String[] {"service-secret", ""}) {
            InternalApiKeyAuthenticationFilter filter =
                    new InternalApiKeyAuthenticationFilter(configuredKey);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/users/id");
            if (!configuredKey.isEmpty()) {
                request.addHeader(InternalApiKeyAuthenticationFilter.HEADER_NAME, "incorrecta");
            }
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(chain.getRequest()).isNull();
        }
    }

    @Test
    void noInterfiereConRutasPublicas() throws Exception {
        InternalApiKeyAuthenticationFilter filter =
                new InternalApiKeyAuthenticationFilter("service-secret");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
    }
}
