package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class FeedProfileResponseTest {

    @Test
    void exponeSoloCamposPublicosYAvatarPorDefecto() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setUsername("@fran");
        user.setDisplayName("Fran");
        user.setEmail("privado@udesa.edu.ar");
        user.setPrivate(true);

        FeedProfileResponse response = FeedProfileResponse.from(user);

        assertThat(response.username()).isEqualTo("@fran");
        assertThat(response.displayName()).isEqualTo("Fran");
        assertThat(response.avatarUrl()).isEqualTo("/media/default-avatar.svg");
        assertThat(response.isPrivate()).isTrue();
        assertThat(Arrays.stream(FeedProfileResponse.class.getRecordComponents())
                .map(component -> component.getName()))
                .containsExactly("id", "username", "displayName", "avatarUrl", "isPrivate")
                .doesNotContain("email", "status", "passwordHash");
    }

    @Test
    void reutilizaLaMismaConstruccionDeUrlsDeMediaQueElPerfilPublico() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setUsername("@fran");
        user.setDisplayName("Fran");
        user.setAvatarKey("avatars/fran.png");

        assertThat(FeedProfileResponse.from(user).avatarUrl())
                .isEqualTo(UserProfileResponse.from(user).avatarUrl())
                .isEqualTo("/media/avatars/fran.png");
        assertThat(FeedProfileResponse.from(user).isPrivate()).isFalse();
    }
}
