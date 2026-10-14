package com.udesax.identity_service.dto;

import com.udesax.identity_service.entity.User;
import java.util.List;
import org.springframework.data.domain.Page;

/** Pagina numerada del buscador del Backoffice (#53/#160), con los totales. */
public record AdminUserSearchPage(
        List<AdminUserSummary> items, int page, int size, long totalElements, int totalPages) {

    public static AdminUserSearchPage from(Page<User> page) {
        return new AdminUserSearchPage(
                page.getContent().stream().map(AdminUserSummary::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
