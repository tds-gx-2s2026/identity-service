package com.udesax.identity_service.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UpdateProfileRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void usernameEsObligatorio() {
        UpdateProfileRequest request = new UpdateProfileRequest(" ", "Ana", "Bio");

        assertThat(validator.validate(request))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("username");
    }

    @Test
    void usernameConservaElFormatoDelRegistro() {
        UpdateProfileRequest request = new UpdateProfileRequest("ana", "Ana", "Bio");

        assertThat(validator.validate(request))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("username");
    }

    @Test
    void bioNoPuedeSuperarLos160Caracteres() {
        UpdateProfileRequest request = new UpdateProfileRequest(
                "@ana", "Ana", "a".repeat(161));

        assertThat(validator.validate(request))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactly("bio");
    }

    @Test
    void aceptaBioDe160Caracteres() {
        UpdateProfileRequest request = new UpdateProfileRequest(
                "@ana", "Ana", "a".repeat(160));

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void aceptaBioEscapadaQueRepresenta160Caracteres() {
        UpdateProfileRequest request = new UpdateProfileRequest(
                "@ana", "Ana", "&lt;".repeat(160));

        assertThat(validator.validate(request)).isEmpty();
    }
}
