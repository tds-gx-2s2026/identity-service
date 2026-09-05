package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FeedProfileResponseTest {

    @Test
    void exponeSoloCamposPublicosYAvatarPorDefecto() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setUsername("@fran");
        user.setDisplayName("Fran");
        user.setEmail("privado@udesa.edu.ar");

        FeedProfileResponse response = FeedProfileResponse.from(user);

        assertThat(response.username()).isEqualTo("@fran");
        assertThat(response.displayName()).isEqualTo("Fran");
        assertThat(response.avatarUrl()).isEqualTo("/media/default-avatar.svg");
        assertThat(response.toString()).doesNotContain("privado@udesa.edu.ar");
    }
}
