package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrivacyPropagationServiceTest {

    @Mock
    private RestTemplate restTemplate;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PrivacyPropagationMarker propagationMarker;

    @InjectMocks
    private PrivacyPropagationService propagationService;

    private static final String SOCIAL_BASE_URL = "http://localhost:8001";
    private static final String API_KEY = "test-internal-api-key";

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(propagationService, "socialServiceBaseUrl", SOCIAL_BASE_URL);
        ReflectionTestUtils.setField(propagationService, "internalApiKey", API_KEY);
    }

    @Test
    void exito2xxLimpiaLaMarcaConElValorLeido() {
        UUID userId = UUID.randomUUID();
        Instant requestedAt = Instant.now();
        User user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(requestedAt);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        String expectedUrl = SOCIAL_BASE_URL + "/internal/users/" + userId + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(HttpEntity.class), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());

        propagationService.acceptPendingFollows(userId);

        ArgumentCaptor<HttpEntity<Void>> entityCaptor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).postForEntity(eq(expectedUrl), entityCaptor.capture(), eq(Void.class));
        assertThat(entityCaptor.getValue().getHeaders().getFirst("X-Internal-Api-Key")).isEqualTo(API_KEY);
        verify(propagationMarker).clearPendingFollowsSync(userId, requestedAt);
    }

    @Test
    void error5xxNoLimpiaYNoLanza() {
        UUID userId = UUID.randomUUID();
        Instant requestedAt = Instant.now();
        User user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(requestedAt);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        String expectedUrl = SOCIAL_BASE_URL + "/internal/users/" + userId + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(HttpEntity.class), eq(Void.class)))
                .thenThrow(new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatCode(() -> propagationService.acceptPendingFollows(userId))
                .doesNotThrowAnyException();

        verify(propagationMarker, never()).clearPendingFollowsSync(any(), any());
    }

    @Test
    void timeoutNoLimpiaYNoLanza() {
        UUID userId = UUID.randomUUID();
        Instant requestedAt = Instant.now();
        User user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setPrivate(false);
        user.setPendingFollowsSyncRequestedAt(requestedAt);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        String expectedUrl = SOCIAL_BASE_URL + "/internal/users/" + userId + "/accept-pending-follows";
        when(restTemplate.postForEntity(eq(expectedUrl), any(HttpEntity.class), eq(Void.class)))
                .thenThrow(new ResourceAccessException("Read timed out"));

        assertThatCode(() -> propagationService.acceptPendingFollows(userId))
                .doesNotThrowAnyException();

        verify(propagationMarker, never()).clearPendingFollowsSync(any(), any());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casosNoLlamanASocial")
    void cuentaPrivadaSinMarcaOInactivaNoLlamaASocial(String descripcion, AccountStatus status, boolean isPrivate, Instant requestedAt) {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setStatus(status);
        user.setPrivate(isPrivate);
        user.setPendingFollowsSyncRequestedAt(requestedAt);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        propagationService.acceptPendingFollows(userId);

        verify(restTemplate, never()).postForEntity(any(), any(), any());
        verify(propagationMarker, never()).clearPendingFollowsSync(any(), any());
    }

    static Stream<Arguments> casosNoLlamanASocial() {
        return Stream.of(
                Arguments.of("Cuenta privada con marca", AccountStatus.ACTIVE, true, Instant.now()),
                Arguments.of("Cuenta publica sin marca", AccountStatus.ACTIVE, false, null),
                Arguments.of("Cuenta inactiva con marca", AccountStatus.SUSPENDED, false, Instant.now())
        );
    }

    @Test
    void usuarioInexistenteNoLlamaASocial() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        propagationService.acceptPendingFollows(userId);

        verify(restTemplate, never()).postForEntity(any(), any(), any());
        verify(propagationMarker, never()).clearPendingFollowsSync(any(), any());
    }
}
