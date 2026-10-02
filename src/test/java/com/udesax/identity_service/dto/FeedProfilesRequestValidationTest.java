package com.udesax.identity_service.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FeedProfilesRequestValidationTest {

    private final Validator validator =
            Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void rechazaIdsNulos() {
        assertThat(validator.validate(new FeedProfilesRequest(Arrays.asList((UUID) null))))
                .anyMatch(violation -> violation.getPropertyPath().toString().equals("ids[0].<list element>"));
    }

    @Test
    void rechazaMasDeCienIds() {
        List<UUID> ids = new ArrayList<>();
        for (int index = 0; index < 101; index++) {
            ids.add(UUID.randomUUID());
        }

        assertThat(validator.validate(new FeedProfilesRequest(ids))).isNotEmpty();
    }
}
