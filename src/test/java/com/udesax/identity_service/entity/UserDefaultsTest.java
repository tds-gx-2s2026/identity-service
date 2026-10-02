package com.udesax.identity_service.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserDefaultsTest {

    @Test
    void nuevoUsuario_tieneDefaultsSegurosDeEstado() {
        // Arrange + Act
        User user = new User();

        // Assert: una cuenta nueva arranca activa, sin verificar, sin fallos ni bloqueo
        assertThat(user.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(user.isEmailVerified()).isFalse();
        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.getLockedUntil()).isNull();
    }
}
