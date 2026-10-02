package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * CSV de usuarios para el Backoffice (#57/#169): RFC 4180 en UTF-8 con BOM para
 * que Excel muestre bien los acentos. Toda celda va entre comillas y la que
 * empieza con un caracter de formula se prefija con apostrofo (regla OWASP de
 * CSV injection); por eso los handles salen como '@ana.
 */
@Component
public class UserCsvExporter {

    private static final String BOM = "﻿";
    private static final String LINE_END = "\r\n";
    private static final List<String> HEADER = List.of("ID", "Handle", "Email", "Estado", "Fecha de Registro");

    public byte[] export(List<User> users) {
        StringBuilder csv = new StringBuilder(BOM);
        appendRow(csv, HEADER);
        for (User user : users) {
            appendRow(
                    csv,
                    List.of(
                            user.getId().toString(),
                            user.getUsername(),
                            user.getEmail(),
                            user.getStatus().name(),
                            registeredAt(user.getCreatedAt())));
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void appendRow(StringBuilder csv, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                csv.append(',');
            }
            csv.append('"')
                    .append(neutralizeFormula(cells.get(i)).replace("\"", "\"\""))
                    .append('"');
        }
        csv.append(LINE_END);
    }

    private String neutralizeFormula(String value) {
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) {
            return "'" + value;
        }
        return value;
    }

    private String registeredAt(Instant createdAt) {
        return createdAt == null
                ? ""
                : createdAt.truncatedTo(ChronoUnit.SECONDS).toString();
    }
}
