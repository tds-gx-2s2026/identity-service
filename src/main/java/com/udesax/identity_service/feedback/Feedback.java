package com.udesax.identity_service.feedback;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "feedback_reports")
@Getter
@Setter
public class Feedback {
    @Id
    private UUID id;

    @Column(nullable = false, name = "user_id")
    private UUID userId;

    @Column(nullable = false, length = 500)
    private String content;

    @Column(nullable = false, length = 7)
    private String platform;

    @Column(nullable = false, name = "app_version", length = 32)
    private String appVersion;

    @Column(nullable = false, name = "created_at")
    private Instant createdAt;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false, name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    // #61: estado en la bandeja del backoffice. Lo cambian solo los UPDATE
    // condicionales de FeedbackRepository; el default cubre los reportes nuevos.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private FeedbackStatus status = FeedbackStatus.NEW;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "read_by")
    private UUID readBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by")
    private UUID resolvedBy;
}
