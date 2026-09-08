package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicProfileResponseTest {

    @Test
    void proyectaSoloLosCamposPublicosIncluidaLaFechaDeRegistro() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("privado@udesa.edu.ar");
        user.setUsername("@ana");
        user.setDisplayName("Ana");
        user.setBio("Bio");
        user.setCreatedAt(Instant.parse("2026-08-01T12:00:00Z"));
        user.setPrivate(true);

        PublicProfileResponse result = PublicProfileResponse.from(user);

        assertThat(result.id()).isEqualTo(user.getId());
        assertThat(result.username()).isEqualTo("@ana");
        assertThat(result.createdAt()).isEqualTo(user.getCreatedAt());
        assertThat(result.isPrivate()).isTrue();
        assertThat(PublicProfileResponse.class.getRecordComponents())
                .extracting(component -> component.getName())
                .doesNotContain("email", "passwordHash");
    }
}
