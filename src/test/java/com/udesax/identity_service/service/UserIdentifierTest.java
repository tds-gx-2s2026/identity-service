package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserIdentifierTest {

    @Test
    void normalizeEmail_convierteAMinusculasConLocaleRoot() {
        assertThat(UserIdentifier.normalizeEmail("Ana@UDESA.edu.ar")).isEqualTo("ana@udesa.edu.ar");
        assertThat(UserIdentifier.normalizeEmail("USER@EXAMPLE.COM")).isEqualTo("user@example.com");
    }

    @Test
    void normalizeEmail_conNullDevuelveNull() {
        assertThat(UserIdentifier.normalizeEmail(null)).isNull();
    }

    @Test
    void normalizeUsername_conArroba_convierteAMinusculas() {
        assertThat(UserIdentifier.normalizeUsername("@Ana")).isEqualTo("@ana");
        assertThat(UserIdentifier.normalizeUsername("@MARTIN_DEMO")).isEqualTo("@martin_demo");
    }

    @Test
    void normalizeUsername_sinArroba_agregaArrobaYConvierteAMinusculas() {
        assertThat(UserIdentifier.normalizeUsername("ana")).isEqualTo("@ana");
        assertThat(UserIdentifier.normalizeUsername("ANA")).isEqualTo("@ana");
        assertThat(UserIdentifier.normalizeUsername("martin_demo")).isEqualTo("@martin_demo");
        assertThat(UserIdentifier.normalizeUsername("MARTIN_DEMO")).isEqualTo("@martin_demo");
    }

    @Test
    void normalizeUsername_conNullDevuelveNull() {
        assertThat(UserIdentifier.normalizeUsername(null)).isNull();
    }
}
