package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.dto.BlockedIdsResponse;
import com.udesax.identity_service.dto.UserSearchPage;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class UserSearchServiceTest {
    // Mismo centinela que UserSearchService: cuando el viewer no bloqueo a nadie
    // (o cuando social todavia no fue consultado en el test) esta es la lista
    // que llega a searchActive para que el NOT IN nunca quede vacio.
    private static final UUID SENTINEL = new UUID(0L, 0L);

    @Mock
    UserRepository users;

    @Mock
    SocialBlockClient social;

    @InjectMocks
    UserSearchService service;

    private User user(String handle) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setUsername("@" + handle);
        u.setUsernameNormalized("@" + handle);
        u.setDisplayName(handle);
        u.setStatus(AccountStatus.ACTIVE);
        return u;
    }

    @Test
    void rejectsEmptyQueryWithoutHittingRepo() {
        assertThatThrownBy(() -> service.search(UUID.randomUUID(), "  ", null))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(users);
    }

    @Test
    void mapsRowsAndBuildsPatternsFromNormalizedQuery() {
        UUID viewer = UUID.randomUUID();
        when(social.blockedIdsFor(viewer)).thenReturn(List.of());
        when(users.searchActive(eq("%ana%"), eq("@ana"), eq("@ana%"), eq("ana%"), eq(List.of(SENTINEL)), eq(21), eq(0)))
                .thenReturn(List.of(user("ana"), user("anabel")));

        UserSearchPage page = service.search(viewer, "@Ana", null);

        assertThat(page.items()).extracting(r -> r.username()).containsExactly("@ana", "@anabel");
        assertThat(page.nextCursor()).isNull(); // fewer than PAGE_SIZE ⇒ no next page
        verify(users).searchActive("%ana%", "@ana", "@ana%", "ana%", List.of(SENTINEL), 21, 0);
    }

    @Test
    void emitsNextCursorWhenAFullPageComesBack() {
        UUID viewer = UUID.randomUUID();
        List<User> full = IntStream.range(0, 21).mapToObj(i -> user("ana" + i)).toList();
        when(social.blockedIdsFor(viewer)).thenReturn(List.of());
        when(users.searchActive(any(), any(), any(), any(), any(), eq(21), eq(0)))
                .thenReturn(full);

        UserSearchPage page = service.search(viewer, "ana", null);

        assertThat(page.items()).hasSize(20); // trimmed to PAGE_SIZE
        assertThat(page.nextCursor()).isNotNull(); // more may exist
        assertThat(SearchCursor.decodeOffset(page.nextCursor())).isEqualTo(20);
    }

    @Test
    void excludesViewerBlocksFromTheQuery() {
        UUID viewer = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        when(social.blockedIdsFor(viewer)).thenReturn(List.of(blocked));
        when(users.searchActive(any(), any(), any(), any(), any(), eq(21), eq(0)))
                .thenReturn(List.of(user("ana")));

        service.search(viewer, "ana", null);

        ArgumentCaptor<List<UUID>> captor = ArgumentCaptor.forClass(List.class);
        verify(users).searchActive(any(), any(), any(), any(), captor.capture(), eq(21), eq(0));
        assertThat(captor.getValue()).containsExactly(blocked, SENTINEL);
    }

    @Test
    void alwaysPassesANonEmptyListSoNotInStaysValid() {
        UUID viewer = UUID.randomUUID();
        when(social.blockedIdsFor(viewer)).thenReturn(List.of());
        when(users.searchActive(any(), any(), any(), any(), any(), eq(21), eq(0)))
                .thenReturn(List.of());

        service.search(viewer, "ana", null);

        ArgumentCaptor<List<UUID>> captor = ArgumentCaptor.forClass(List.class);
        verify(users).searchActive(any(), any(), any(), any(), captor.capture(), eq(21), eq(0));
        assertThat(captor.getValue()).containsExactly(new UUID(0L, 0L));
    }

    @Test
    void rejectsBadQueryBeforeCallingSocial() {
        assertThatThrownBy(() -> service.search(UUID.randomUUID(), "  ", null))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(social);
        verifyNoInteractions(users);
    }

    @Test
    void rejectsBadCursorBeforeCallingSocial() {
        // Simetrico al de arriba: query y cursor se validan en el mismo tramo,
        // antes de la unica llamada a social.blockedIdsFor. Sin este test, un
        // reorden que solo afecte cursor-vs-social pasaria inadvertido.
        assertThatThrownBy(() -> service.search(UUID.randomUUID(), "ana", "not-base64!!"))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(social);
        verifyNoInteractions(users);
    }

    @Test
    void propagatesSocialFailureAsUnavailable() {
        UUID viewer = UUID.randomUUID();
        when(social.blockedIdsFor(viewer))
                .thenThrow(
                        new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio social no disponible"));

        assertThatThrownBy(() -> service.search(viewer, "ana", null)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(users);
    }

    @Test
    void doesNotSearchWithATruncatedBlockSet() {
        // Regresion del P1 de review: con el cliente real, una respuesta de social
        // con truncated=true no puede llegar a ejecutar la busqueda con el set
        // parcial. Se usa el SocialBlockClient real (no el mock) para que el test
        // cubra el cableado cliente -> servicio y no solo cada mitad por separado.
        RestTemplate rest = mock(RestTemplate.class);
        SocialBlockClient realSocial = new SocialBlockClient(rest);
        ReflectionTestUtils.setField(realSocial, "socialServiceBaseUrl", "http://social:8001");
        ReflectionTestUtils.setField(realSocial, "internalApiKey", "test-key");
        when(rest.exchange(any(String.class), eq(HttpMethod.GET), any(), eq(BlockedIdsResponse.class)))
                .thenReturn(ResponseEntity.ok(new BlockedIdsResponse(List.of(UUID.randomUUID()), true)));
        UserSearchService withRealSocial = new UserSearchService(users, realSocial);

        assertThatThrownBy(() -> withRealSocial.search(UUID.randomUUID(), "ana", null))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verifyNoInteractions(users);
    }

    @Test
    void doesNotPostFilterBlockedRowsInJava() {
        // El bloqueo se excluye dentro del SQL, antes del LIMIT. Este test fija esa
        // division de trabajo: el repo (mockeado) devuelve 21 filas y una de ellas
        // lleva el id bloqueado, asi que un filtro posterior en Java devolveria 19
        // items y una pagina corta. Con el id bloqueado fuera de las filas, como
        // estaba antes, la version con post-filtro pasaria igual.
        UUID viewer = UUID.randomUUID();
        List<User> rows = new ArrayList<>(
                IntStream.range(0, 21).mapToObj(i -> user("u" + i)).toList());
        UUID blocked = rows.get(5).getId();
        when(social.blockedIdsFor(viewer)).thenReturn(List.of(blocked));
        when(users.searchActive(any(), any(), any(), any(), any(), eq(21), eq(0)))
                .thenReturn(rows);

        UserSearchPage page = service.search(viewer, "u", null);

        assertThat(page.items()).hasSize(20);
        assertThat(page.nextCursor()).isNotNull();
    }
}
