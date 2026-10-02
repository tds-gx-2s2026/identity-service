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
    // Centinela compartido: representa "sin bloqueos" en los tests que no
    // ejercitan el filtrado en si. SQL no admite NOT IN () vacio, por eso
    // el llamante siempre manda un UUID que ningun usuario puede tener.
    private static final List<UUID> NO_BLOCKED_IDS = List.of(new UUID(0L, 0L));

    @Autowired
    UserRepository users;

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

        List<User> rows = users.searchActive("%juan%", "@juan", "@juan%", "juan%", NO_BLOCKED_IDS, 20, 0);

        assertThat(rows).extracting(User::getUsernameNormalized).containsExactlyInAnyOrder("@juanperez", "@maria");
    }

    @Test
    void ranksExactThenPrefixThenContains() {
        user("juan", "Zzz", AccountStatus.ACTIVE); // exact handle
        user("juanita", "Zzz", AccountStatus.ACTIVE); // prefix handle
        user("zzz", "Juan Lopez", AccountStatus.ACTIVE); // display-name prefix
        user("pepe", "De Juan", AccountStatus.ACTIVE); // contains only

        List<User> rows = users.searchActive("%juan%", "@juan", "@juan%", "juan%", NO_BLOCKED_IDS, 20, 0);

        assertThat(rows).extracting(User::getUsernameNormalized).containsExactly("@juan", "@juanita", "@zzz", "@pepe");
    }

    @Test
    void excludesNonActiveAndAppliesLimit() {
        user("juansusp", "x", AccountStatus.SUSPENDED);
        user("juana", "x", AccountStatus.ACTIVE);
        user("juanb", "x", AccountStatus.ACTIVE);

        List<User> page = users.searchActive("%juan%", "@juan", "@juan%", "juan%", NO_BLOCKED_IDS, 1, 0);
        assertThat(page).hasSize(1);

        List<User> all = users.searchActive("%juan%", "@juan", "@juan%", "juan%", NO_BLOCKED_IDS, 20, 0);
        assertThat(all).extracting(User::getUsernameNormalized).doesNotContain("@juansusp");
    }

    // Pinea la exclusion por identidad con un set de candidatos chico: el
    // bloqueado desaparece y no queda hueco. No cruza el limite de pagina
    // (ver excludesBlockedIdAcrossPageBoundaryAndBackfillsFreedSlot para eso).
    @Test
    void excludesBlockedIdWhenFewCandidatesMatch() {
        user("ana", "Ana Juana", AccountStatus.ACTIVE);
        user("juanperez", "Juan Perez", AccountStatus.ACTIVE);
        users.flush();
        UUID blocked =
                users.findByUsernameNormalized("@juanperez").orElseThrow().getId();

        List<User> rows = users.searchActive("%juan%", "@juan", "@juan%", "juan%", List.of(blocked), 20, 0);

        assertThat(rows).extracting(User::getUsernameNormalized).containsExactly("@ana");
    }

    @Test
    void sentinelOnlyListExcludesNobody() {
        user("juanperez", "Juan Perez", AccountStatus.ACTIVE);

        List<User> rows = users.searchActive("%juan%", "@juan", "@juan%", "juan%", NO_BLOCKED_IDS, 20, 0);

        assertThat(rows).hasSize(1);
    }

    // Prueba el caso que motiva esta tarea: 6 candidatos empatados en el mismo
    // tier de ranking (contienen "juan" solo en el display name, ninguno es
    // exact/prefix handle ni prefix de nombre), ordenados alfabeticamente por
    // username_normalized -> usera < userb < userc < userd < usere < userf.
    // Con limit=5 y sin bloqueos la pagina cortaria en usere y dejaria a userf
    // afuera. Bloqueamos userc, que cae DENTRO de esa ventana de 5: si el
    // filtro corriera despues del LIMIT (en Java, tras traer la pagina), la
    // pagina volveria con 4 filas y userf seguiria sin aparecer. Si corre
    // dentro del SQL, antes del LIMIT, la pagina sigue teniendo 5 filas y
    // userf sube a ocupar el lugar que userc dejo libre.
    @Test
    void excludesBlockedIdAcrossPageBoundaryAndBackfillsFreedSlot() {
        user("usera", "Zzz Juan A", AccountStatus.ACTIVE);
        user("userb", "Zzz Juan B", AccountStatus.ACTIVE);
        user("userc", "Zzz Juan C", AccountStatus.ACTIVE);
        user("userd", "Zzz Juan D", AccountStatus.ACTIVE);
        user("usere", "Zzz Juan E", AccountStatus.ACTIVE);
        user("userf", "Zzz Juan F", AccountStatus.ACTIVE);
        users.flush();
        UUID blocked = users.findByUsernameNormalized("@userc").orElseThrow().getId();

        List<User> rows = users.searchActive("%juan%", "@juan", "@juan%", "juan%", List.of(blocked), 5, 0);

        assertThat(rows)
                .extracting(User::getUsernameNormalized)
                .containsExactly("@usera", "@userb", "@userd", "@usere", "@userf");
    }
}
