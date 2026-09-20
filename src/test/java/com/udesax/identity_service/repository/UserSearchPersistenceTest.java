package com.udesax.identity_service.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
@Tag("integration")
class UserSearchPersistenceTest {
  @Autowired UserRepository users;

  private void user(String handle, String displayName, AccountStatus status) {
    User u = new User();
    u.setUsername("@" + handle);
    u.setUsernameNormalized("@" + handle.toLowerCase());
    u.setDisplayName(displayName);
    u.setEmail(handle + "@example.com");
    u.setPasswordHash("x");
    u.setStatus(status);
    // saveAndFlush: the search query is native; Hibernate does not auto-flush
    // pending inserts before a native query, so we must flush here.
    users.saveAndFlush(u);
  }

  @Test
  void matchesPartialCaseInsensitiveOnHandleAndDisplayName() {
    user("juanperez", "Juan Perez", AccountStatus.ACTIVE);
    user("maria", "Ana Juana", AccountStatus.ACTIVE); // matches 'juan' via display name
    user("otro", "Otro", AccountStatus.ACTIVE);

    List<User> rows =
        users.searchActive(
            "%juan%", "@juan", "@juan%", "juan%", List.of(new UUID(0L, 0L)), 20, 0);

    assertThat(rows).extracting(User::getUsernameNormalized)
        .containsExactlyInAnyOrder("@juanperez", "@maria");
  }

  @Test
  void ranksExactThenPrefixThenContains() {
    user("juan", "Zzz", AccountStatus.ACTIVE); // exact handle
    user("juanita", "Zzz", AccountStatus.ACTIVE); // prefix handle
    user("zzz", "Juan Lopez", AccountStatus.ACTIVE); // display-name prefix
    user("pepe", "De Juan", AccountStatus.ACTIVE); // contains only

    List<User> rows =
        users.searchActive(
            "%juan%", "@juan", "@juan%", "juan%", List.of(new UUID(0L, 0L)), 20, 0);

    assertThat(rows).extracting(User::getUsernameNormalized)
        .containsExactly("@juan", "@juanita", "@zzz", "@pepe");
  }

  @Test
  void excludesNonActiveAndAppliesLimit() {
    user("juansusp", "x", AccountStatus.SUSPENDED);
    user("juana", "x", AccountStatus.ACTIVE);
    user("juanb", "x", AccountStatus.ACTIVE);

    List<User> page =
        users.searchActive(
            "%juan%", "@juan", "@juan%", "juan%", List.of(new UUID(0L, 0L)), 1, 0);
    assertThat(page).hasSize(1);

    List<User> all =
        users.searchActive(
            "%juan%", "@juan", "@juan%", "juan%", List.of(new UUID(0L, 0L)), 20, 0);
    assertThat(all).extracting(User::getUsernameNormalized).doesNotContain("@juansusp");
  }

  @Test
  void excludesBlockedIdsAndStillFillsThePage() {
    user("ana", "Ana Juana", AccountStatus.ACTIVE);
    user("juanperez", "Juan Perez", AccountStatus.ACTIVE);
    users.flush();
    UUID blocked = users.findByUsernameNormalized("@juanperez").orElseThrow().getId();

    List<User> rows =
        users.searchActive("%juan%", "@juan", "@juan%", "juan%", List.of(blocked), 20, 0);

    assertThat(rows).extracting(User::getUsernameNormalized).containsExactly("@ana");
  }

  @Test
  void sentinelOnlyListExcludesNobody() {
    user("juanperez", "Juan Perez", AccountStatus.ACTIVE);

    List<User> rows =
        users.searchActive(
            "%juan%", "@juan", "@juan%", "juan%", List.of(new UUID(0L, 0L)), 20, 0);

    assertThat(rows).hasSize(1);
  }
}
