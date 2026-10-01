package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.EmailDomainNotAllowedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Restricción institucional de dominios para el alta de administradores (CA.4
 * de #50). Configurable con app.admin.allowed-email-domains; vacía = sin
 * restricción, porque el criterio la exige solo "si se define".
 */
@Component
public class AdminEmailDomainPolicy {

    private final List<String> allowedDomains;

    public AdminEmailDomainPolicy(@Value("${app.admin.allowed-email-domains:}") String allowedDomains) {
        this.allowedDomains = Arrays.stream(allowedDomains.split(","))
                .map(domain -> domain.trim().toLowerCase(Locale.ROOT))
                .map(domain -> domain.startsWith("@") ? domain.substring(1) : domain)
                .filter(domain -> !domain.isEmpty())
                .toList();
    }

    /** @param normalizedEmail email ya validado y en minúsculas. */
    public void validate(String normalizedEmail) {
        if (allowedDomains.isEmpty()) {
            return;
        }
        String domain = normalizedEmail.substring(normalizedEmail.lastIndexOf('@') + 1);
        // Igualdad exacta: "udesa.edu.ar" no habilita "mail.udesa.edu.ar" ni "evil-udesa.edu.ar".
        if (!allowedDomains.contains(domain)) {
            throw new EmailDomainNotAllowedException(allowedDomains);
        }
    }
}
