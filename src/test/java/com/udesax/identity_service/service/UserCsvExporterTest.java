package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UserCsvExporterTest {

    private static final String BOM = "﻿";
    private static final String HEADER = "\"ID\",\"Handle\",\"Email\",\"Estado\",\"Fecha de Registro\"\r\n";
    private static final UUID ID = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");

    private final UserCsvExporter exporter = new UserCsvExporter();

    @Test
    void sinUsuariosDevuelveBomYEncabezado() {
        assertThat(csv(List.of())).isEqualTo(BOM + HEADER);
    }

    @Test
    void generaLasColumnasDeCa1EnUtf8ConCrlf() {
        User user =
                user("@ana", "ana@udesa.edu.ar", AccountStatus.SUSPENDED, Instant.parse("2026-08-13T15:04:05.123456Z"));

        // El handle empieza con "@": se escapa con apostrofo (regla OWASP de CSV injection).
        assertThat(csv(List.of(user)))
                .isEqualTo(BOM + HEADER
                        + "\"550e8400-e29b-41d4-a716-446655440000\",\"'@ana\",\"ana@udesa.edu.ar\","
                        + "\"SUSPENDED\",\"2026-08-13T15:04:05Z\"\r\n");
    }

    @Test
    void conservaElOrdenRecibido() {
        User first = user("@primero", "primero@udesa.edu.ar", AccountStatus.ACTIVE, Instant.EPOCH);
        User second = user("@segundo", "segundo@udesa.edu.ar", AccountStatus.ACTIVE, Instant.EPOCH);

        assertThat(csv(List.of(first, second))).containsSubsequence("primero@udesa.edu.ar", "segundo@udesa.edu.ar");
    }

    @Test
    void escapaComillasDentroDeUnCampo() {
        User user = user("@ana", "a\"b@udesa.edu.ar", AccountStatus.ACTIVE, Instant.EPOCH);

        assertThat(csv(List.of(user))).contains(",\"a\"\"b@udesa.edu.ar\",");
    }

    @ParameterizedTest
    @ValueSource(strings = {"=cmd@x.com", "+cmd@x.com", "-cmd@x.com", "@cmd@x.com", "\tcmd@x.com", "\rcmd@x.com"})
    void prefijaConApostrofoLasCeldasQuePodrianSerFormulas(String email) {
        User user = user("@ana", email, AccountStatus.ACTIVE, Instant.EPOCH);

        assertThat(csv(List.of(user))).contains(",\"'" + email + "\",");
    }

    @Test
    void fechaDeRegistroFaltanteQuedaVacia() {
        User user = user("@ana", "ana@udesa.edu.ar", AccountStatus.ACTIVE, null);

        assertThat(csv(List.of(user))).endsWith(",\"ACTIVE\",\"\"\r\n");
    }

    private String csv(List<User> users) {
        return new String(exporter.export(users), StandardCharsets.UTF_8);
    }

    private User user(String handle, String email, AccountStatus status, Instant createdAt) {
        User user = new User();
        user.setId(ID);
        user.setUsername(handle);
        user.setUsernameNormalized(handle);
        user.setEmail(email);
        user.setStatus(status);
        user.setCreatedAt(createdAt);
        return user;
    }
}
