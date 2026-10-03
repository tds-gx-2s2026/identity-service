package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.User;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class SuperAdminBootstrapTest {

    @Mock
    AdminAccountService adminAccountService;

    @Test
    void sinEmailConfiguradoNoHaceNada() throws Exception {
        bootstrap("", "", "", "").run(null);

        verify(adminAccountService, never()).bootstrapSuperAdmin(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void conLaConfiguracionCompletaDelegaEnElServicio() throws Exception {
        when(adminAccountService.bootstrapSuperAdmin("root@udesa.edu.ar", "@root_admin", "Root Admin", "Bootstrap123"))
                .thenReturn(Optional.of(new User()));

        bootstrap("root@udesa.edu.ar", "@root_admin", "Root Admin", "Bootstrap123")
                .run(null);

        verify(adminAccountService)
                .bootstrapSuperAdmin("root@udesa.edu.ar", "@root_admin", "Root Admin", "Bootstrap123");
    }

    @Test
    void siYaHabiaUnSuperadminArrancaIgual() {
        when(adminAccountService.bootstrapSuperAdmin(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(Optional.empty());

        assertThatCode(() -> bootstrap("root@udesa.edu.ar", "@root_admin", "Root Admin", "Bootstrap123")
                        .run(null))
                .doesNotThrowAnyException();
    }

    @Test
    void conLaConfiguracionIncompletaFallaElArranque() {
        assertThatThrownBy(() -> bootstrap("root@udesa.edu.ar", "@root_admin", "Root Admin", " ")
                        .run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BOOTSTRAP_SUPERADMIN_PASSWORD");
        verify(adminAccountService, never()).bootstrapSuperAdmin(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void otraReplicaQueLoCreoPrimeroNoFallaElArranque() {
        when(adminAccountService.bootstrapSuperAdmin(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatCode(() -> bootstrap("root@udesa.edu.ar", "@root_admin", "Root Admin", "Bootstrap123")
                        .run(null))
                .doesNotThrowAnyException();
    }

    private SuperAdminBootstrap bootstrap(String email, String username, String displayName, String password) {
        return new SuperAdminBootstrap(adminAccountService, email, username, displayName, password);
    }
}
