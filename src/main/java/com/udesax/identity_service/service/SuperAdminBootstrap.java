package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Crea el primer SUPERADMIN al arrancar (#66) a partir de BOOTSTRAP_SUPERADMIN_*.
 * Sin email configurado no hace nada; con la configuración incompleta o inválida
 * falla el arranque, para que un error de deploy no pase desapercibido.
 */
@Component
public class SuperAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminBootstrap.class);

    private final AdminAccountService adminAccountService;
    private final String email;
    private final String username;
    private final String displayName;
    private final String password;

    public SuperAdminBootstrap(
            AdminAccountService adminAccountService,
            @Value("${app.admin.bootstrap.email:}") String email,
            @Value("${app.admin.bootstrap.username:}") String username,
            @Value("${app.admin.bootstrap.display-name:}") String displayName,
            @Value("${app.admin.bootstrap.password:}") String password) {
        this.adminAccountService = adminAccountService;
        this.email = email;
        this.username = username;
        this.displayName = displayName;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank()) {
            return;
        }
        requireConfigured(username, "BOOTSTRAP_SUPERADMIN_USERNAME");
        requireConfigured(displayName, "BOOTSTRAP_SUPERADMIN_DISPLAY_NAME");
        requireConfigured(password, "BOOTSTRAP_SUPERADMIN_PASSWORD");

        Optional<User> created;
        try {
            created = adminAccountService.bootstrapSuperAdmin(email, username, displayName, password);
        } catch (DataIntegrityViolationException e) {
            // Otra réplica lo creó entre el chequeo y el insert: el resultado es el mismo.
            log.info("Bootstrap de SUPERADMIN omitido: otra instancia ya lo creó");
            return;
        }
        if (created.isPresent()) {
            log.info("Bootstrap: SUPERADMIN {} creado", created.get().getEmail());
        } else {
            log.info("Bootstrap de SUPERADMIN omitido: ya existe uno");
        }
    }

    private static void requireConfigured(String value, String variable) {
        if (value.isBlank()) {
            throw new IllegalStateException("BOOTSTRAP_SUPERADMIN_EMAIL está definido pero falta " + variable);
        }
    }
}
