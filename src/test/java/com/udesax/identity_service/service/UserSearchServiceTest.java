package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.dto.UserSearchPage;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class UserSearchServiceTest {
  // Mismo centinela que UserSearchService pasa hoy: sin cliente de bloqueos
  // todavia (llega en la tarea 4), el service siempre manda esta lista fija.
  private static final UUID SENTINEL = new UUID(0L, 0L);

  @Mock UserRepository users;
  @InjectMocks UserSearchService service;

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
    assertThatThrownBy(() -> service.search("  ", null))
        .isInstanceOf(ResponseStatusException.class);
    verifyNoInteractions(users);
  }

  @Test
  void mapsRowsAndBuildsPatternsFromNormalizedQuery() {
    when(users.searchActive(
            eq("%ana%"), eq("@ana"), eq("@ana%"), eq("ana%"), eq(List.of(SENTINEL)), eq(21), eq(0)))
        .thenReturn(List.of(user("ana"), user("anabel")));

    UserSearchPage page = service.search("@Ana", null);

    assertThat(page.items()).extracting(r -> r.username()).containsExactly("@ana", "@anabel");
    assertThat(page.nextCursor()).isNull(); // fewer than PAGE_SIZE ⇒ no next page
    verify(users).searchActive("%ana%", "@ana", "@ana%", "ana%", List.of(SENTINEL), 21, 0);
  }

  @Test
  void emitsNextCursorWhenAFullPageComesBack() {
    List<User> full = IntStream.range(0, 21).mapToObj(i -> user("ana" + i)).toList();
    when(users.searchActive(any(), any(), any(), any(), any(), eq(21), eq(0))).thenReturn(full);

    UserSearchPage page = service.search("ana", null);

    assertThat(page.items()).hasSize(20); // trimmed to PAGE_SIZE
    assertThat(page.nextCursor()).isNotNull(); // more may exist
    assertThat(SearchCursor.decodeOffset(page.nextCursor())).isEqualTo(20);
  }
}
