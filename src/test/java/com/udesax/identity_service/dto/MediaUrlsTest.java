package com.udesax.identity_service.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.support.PrefijoDeMediaPorDefecto;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Contrato de URLs públicas de media (spec #191): identity emite sus URLs bajo un
 * prefijo configurable, con default igual al comportamiento previo.
 */
@ExtendWith(PrefijoDeMediaPorDefecto.class)
class MediaUrlsTest {

    @Test
    void sinConfiguracionEmiteLasUrlsActuales() {
        User conImagenes = usuario("avatar.png", "header.jpg");
        User sinImagenes = usuario(null, null);

        assertThat(UserProfileResponse.from(conImagenes).avatarUrl()).isEqualTo("/media/avatar.png");
        assertThat(UserProfileResponse.from(conImagenes).headerUrl()).isEqualTo("/media/header.jpg");
        assertThat(UserProfileResponse.from(sinImagenes).avatarUrl()).isEqualTo("/media/default-avatar.svg");
        assertThat(UserProfileResponse.from(sinImagenes).headerUrl()).isNull();
    }

    @Test
    void conPrefijoDelGatewayTodasLasRespuestasEmitenBajoApiIdentityMedia() {
        MediaUrls.configure("/api/identity/media");
        User user = usuario("avatar.png", "header.jpg");

        assertThat(UserProfileResponse.from(user).avatarUrl()).isEqualTo("/api/identity/media/avatar.png");
        assertThat(UserProfileResponse.from(user).headerUrl()).isEqualTo("/api/identity/media/header.jpg");
        assertThat(PublicProfileResponse.from(user).avatarUrl()).isEqualTo("/api/identity/media/avatar.png");
        assertThat(PublicProfileResponse.from(user).headerUrl()).isEqualTo("/api/identity/media/header.jpg");
        assertThat(FeedProfileResponse.from(user).avatarUrl()).isEqualTo("/api/identity/media/avatar.png");
        assertThat(UserSearchResult.from(user).avatarUrl()).isEqualTo("/api/identity/media/avatar.png");
    }

    @Test
    void conPrefijoDelGatewayElAvatarPorDefectoTambienLoUsa() {
        MediaUrls.configure("/api/identity/media");
        User user = usuario(null, null);

        assertThat(UserProfileResponse.from(user).avatarUrl()).isEqualTo("/api/identity/media/default-avatar.svg");
        assertThat(PublicProfileResponse.from(user).avatarUrl()).isEqualTo("/api/identity/media/default-avatar.svg");
        assertThat(FeedProfileResponse.from(user).avatarUrl()).isEqualTo("/api/identity/media/default-avatar.svg");
        assertThat(UserSearchResult.from(user).avatarUrl()).isEqualTo("/api/identity/media/default-avatar.svg");
        assertThat(PublicProfileResponse.from(user).headerUrl()).isNull();
    }

    @Test
    void unaImagenYaGuardadaSeEmiteConElPrefijoNuevoSinCambiarSuClave() {
        User user = usuario("7d1c0e3a-avatar.png", null);
        assertThat(MediaUrls.avatar(user)).isEqualTo("/media/7d1c0e3a-avatar.png");

        MediaUrls.configure("/api/identity/media");

        assertThat(user.getAvatarKey()).isEqualTo("7d1c0e3a-avatar.png");
        assertThat(MediaUrls.avatar(user)).isEqualTo("/api/identity/media/7d1c0e3a-avatar.png");
    }

    @Test
    void normalizaLaBarraFinalParaNoEmitirDobleBarra() {
        MediaUrls.configure("/api/identity/media/");

        assertThat(MediaUrls.media("k.png")).isEqualTo("/api/identity/media/k.png");
        assertThat(MediaUrls.defaultAvatar()).isEqualTo("/api/identity/media/default-avatar.svg");
    }

    @Test
    void recortaLosEspaciosAlrededorDelPrefijo() {
        MediaUrls.configure("  /api/identity/media  ");

        assertThat(MediaUrls.media("k.png")).isEqualTo("/api/identity/media/k.png");
        assertThat(MediaUrls.defaultAvatar()).isEqualTo("/api/identity/media/default-avatar.svg");
    }

    @Test
    void admiteUnPrefijoAbsolutoParaStorageExterno() {
        MediaUrls.configure("https://media.example.com/identity");

        assertThat(MediaUrls.media("k.png")).isEqualTo("https://media.example.com/identity/k.png");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
            strings = {
                "   ",
                "api/identity/media",
                "ftp://media.example.com",
                "//api/identity/media",
                "/",
                "///",
                "http://",
                "https://",
                "http:///identity",
                "https:///identity",
                "  ///  "
            })
    void rechazaPrefijosInvalidosNombrandoLaVariable(String prefijo) {
        assertThatThrownBy(() -> MediaUrls.configure(prefijo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MEDIA_PUBLIC_PREFIX");
    }

    @Test
    void unPrefijoInvalidoNoAlteraElVigente() {
        MediaUrls.configure("/api/identity/media");

        assertThatThrownBy(() -> MediaUrls.configure("sin-barra")).isInstanceOf(IllegalArgumentException.class);
        assertThat(MediaUrls.media("k.png")).isEqualTo("/api/identity/media/k.png");
    }

    private static User usuario(String avatarKey, String headerKey) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setUsername("@fran");
        user.setDisplayName("Fran");
        user.setAvatarKey(avatarKey);
        user.setHeaderKey(headerKey);
        return user;
    }
}
