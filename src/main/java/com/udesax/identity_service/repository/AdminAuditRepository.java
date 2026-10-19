package com.udesax.identity_service.repository;

import com.udesax.identity_service.entity.AdminAuditLog;
import jakarta.persistence.EntityManager;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

/** Solo inserción y lectura: no expone operaciones de modificación ni borrado. */
@Repository
@RequiredArgsConstructor
public class AdminAuditRepository {

    private final EntityManager entityManager;

    public void insert(AdminAuditLog entry) {
        entityManager.persist(entry);
        entityManager.flush();
    }

    public Page<AdminAuditLog> findPage(int page, int size) {
        List<AdminAuditLog> entries = entityManager
                .createQuery(
                        "SELECT log FROM AdminAuditLog log ORDER BY log.createdAt DESC, log.id DESC",
                        AdminAuditLog.class)
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();
        long total = entityManager
                .createQuery("SELECT count(log) FROM AdminAuditLog log", Long.class)
                .getSingleResult();
        return new PageImpl<>(entries, PageRequest.of(page, size), total);
    }
}
