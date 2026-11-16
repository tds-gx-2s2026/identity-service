package com.udesax.identity_service.feedback;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {
    long countByUserIdAndCreatedAtAfter(UUID userId, Instant since);

    @Query(
            value =
                    "SELECT * FROM feedback_reports WHERE sent_at IS NULL AND next_attempt_at <= :now ORDER BY next_attempt_at, id LIMIT 20 FOR UPDATE SKIP LOCKED",
            nativeQuery = true)
    List<Feedback> lockPending(@Param("now") Instant now);
}
