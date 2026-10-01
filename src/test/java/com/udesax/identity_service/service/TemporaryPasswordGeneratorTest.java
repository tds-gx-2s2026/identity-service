package com.udesax.identity_service.service;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class TemporaryPasswordGeneratorTest {

    private final TemporaryPasswordGenerator generator = new TemporaryPasswordGenerator();

    @RepeatedTest(50)
    void siempreCumpleLaPoliticaDeContrasenas() {
        String password = generator.generate();

        assertThat(password).hasSize(16);
        assertThatCode(() -> PasswordPolicy.validate(password)).doesNotThrowAnyException();
    }

    @Test
    void noRepiteContrasenas() {
        Set<String> generated = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            generated.add(generator.generate());
        }
        assertThat(generated).hasSize(200);
    }

    @Test
    void evitaCaracteresQueSeConfundenAlDictarla() {
        for (int i = 0; i < 200; i++) {
            assertThat(generator.generate()).doesNotContainAnyWhitespaces().matches("[^0O1lI]+");
        }
    }
}
