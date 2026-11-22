package com.udesax.identity_service.feedback;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {
    long countByUserIdAndCreatedAtAfter(UUID userId, Instant since);

    @Query(
            value =
                    "SELECT * FROM feedback_reports WHERE sent_at IS NULL AND next_attempt_at <= :now ORDER BY next_attempt_at, id LIMIT 20 FOR UPDATE SKIP LOCKED",
            nativeQuery = true)
    List<Feedback> lockPending(@Param("now") Instant now);

    /** Bandeja del backoffice (#61), del mas nuevo al mas viejo. */
    @Query(
            value = "SELECT f FROM Feedback f WHERE f.status IN :statuses ORDER BY f.createdAt DESC, f.id DESC",
            countQuery = "SELECT count(f) FROM Feedback f WHERE f.status IN :statuses")
    Page<Feedback> findInbox(@Param("statuses") Collection<FeedbackStatus> statuses, Pageable pageable);

    /**
     * NEW -> READ. Condicional sobre el estado para que dos administradores no
     * se pisen; devuelve 0 si el reporte no existe o ya no estaba NEW.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value = "UPDATE feedback_reports SET status = 'READ', read_at = :now, read_by = :actor"
                    + " WHERE id = :id AND status = 'NEW'",
            nativeQuery = true)
    int markRead(@Param("id") UUID id, @Param("actor") UUID actor, @Param("now") Instant now);

    /** NEW o READ -> RESOLVED; si estaba sin leer tambien queda leido por quien lo resolvio. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value = "UPDATE feedback_reports SET status = 'RESOLVED', resolved_at = :now, resolved_by = :actor,"
                    + " read_at = COALESCE(read_at, :now), read_by = COALESCE(read_by, :actor)"
                    + " WHERE id = :id AND status <> 'RESOLVED'",
            nativeQuery = true)
    int resolve(@Param("id") UUID id, @Param("actor") UUID actor, @Param("now") Instant now);
}
