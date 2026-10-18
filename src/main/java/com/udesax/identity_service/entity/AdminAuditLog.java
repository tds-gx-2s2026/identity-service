package com.udesax.identity_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

@Entity
@Table(name = "admin_audit_logs")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "actor_id", nullable = false, updatable = false)
    private UUID actorId;

    @Column(name = "actor_email", nullable = false, length = 320, updatable = false)
    private String actorEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64, updatable = false)
    private AdminAuditAction action;

    @Column(name = "target_user_id", updatable = false)
    private UUID targetUserId;

    @Column(columnDefinition = "TEXT", updatable = false)
    private String detail;

    public AdminAuditLog(
            Instant createdAt,
            UUID actorId,
            String actorEmail,
            AdminAuditAction action,
            UUID targetUserId,
            String detail) {
        this.createdAt = createdAt;
        this.actorId = actorId;
        this.actorEmail = actorEmail;
        this.action = action;
        this.targetUserId = targetUserId;
        this.detail = detail;
    }
}
