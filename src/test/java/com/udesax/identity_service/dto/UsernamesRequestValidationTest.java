package com.udesax.identity_service.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class UsernamesRequestValidationTest {

    private final Validator validator =
            Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void aceptaHastaDiezUsernames() {
        List<String> usernames =
                IntStream.range(0, 10).mapToObj(index -> "@user" + index).toList();

        assertThat(validator.validate(new UsernamesRequest(usernames))).isEmpty();
    }

    @Test
    void rechazaMasDeDiezUsernames() {
        List<String> usernames =
                IntStream.range(0, 11).mapToObj(index -> "@user" + index).toList();

        assertThat(validator.validate(new UsernamesRequest(usernames))).isNotEmpty();
    }

    @Test
    void rechazaListaAusenteOVacia() {
        assertThat(validator.validate(new UsernamesRequest(null))).isNotEmpty();
        assertThat(validator.validate(new UsernamesRequest(List.of()))).isNotEmpty();
    }

    @Test
    void rechazaElementosNulosOVacios() {
        assertThat(validator.validate(new UsernamesRequest(Arrays.asList("@ana", null))))
                .isNotEmpty();
        assertThat(validator.validate(new UsernamesRequest(List.of("@ana", ""))))
                .isNotEmpty();
        assertThat(validator.validate(new UsernamesRequest(List.of("   ")))).isNotEmpty();
    }
}
