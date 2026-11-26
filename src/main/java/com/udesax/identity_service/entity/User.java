package com.udesax.identity_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "users")
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, unique = true, length = 320)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "display_name")
    private String displayName;

    @Column(length = 160)
    private String bio;

    @Column(name = "avatar_key", length = 512)
    private String avatarKey;

    @Column(name = "header_key", length = 512)
    private String headerKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Role role = Role.USER;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @Column(name = "username", nullable = false, length = 15)
    private String username;

    @Column(name = "username_normalized", nullable = false, unique = true, length = 15)
    private String usernameNormalized;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AccountStatus status = AccountStatus.ACTIVE;

    @Column(name = "terms_accepted", nullable = false)
    private boolean termsAccepted;

    @Column(name = "terms_accepted_at")
    private Instant termsAcceptedAt;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts = 0;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "admin_failed_login_attempts", nullable = false)
    private int adminFailedLoginAttempts = 0;

    @Column(name = "admin_locked_until")
    private Instant adminLockedUntil;

    /** Último inicio de sesión exitoso (#172); null si no entró desde que se registra. */
    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword = false;

    @Column(name = "temporary_password_expires_at")
    private Instant temporaryPasswordExpiresAt;

    @Column(name = "failed_password_change_attempts", nullable = false)
    private int failedPasswordChangeAttempts = 0;

    @Column(name = "password_reset_token")
    private String passwordResetToken;

    @Column(name = "password_reset_token_expires_at")
    private Instant passwordResetTokenExpiresAt;

    @Column(name = "password_reset_request_count")
    private int passwordResetRequestCount = 0;

    @Column(name = "password_reset_window_start")
    private Instant passwordResetWindowStart;

    @Column(name = "is_private", nullable = false)
    private boolean isPrivate = false;

    @Column(name = "suspension_reason", columnDefinition = "TEXT")
    private String suspensionReason;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Column(name = "suspended_by")
    private UUID suspendedBy;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "social_propagated_at")
    private Instant socialPropagatedAt;

    @Column(name = "post_propagated_at")
    private Instant postPropagatedAt;

    @Column(name = "messaging_propagated_at")
    private Instant messagingPropagatedAt;

    @Column(name = "pending_follows_sync_requested_at")
    private Instant pendingFollowsSyncRequestedAt;

    @PrePersist
    @PreUpdate
    void ensureDeletedAtSetOnStatusChange() {
        if (this.status == AccountStatus.DELETED && this.deletedAt == null) {
            this.deletedAt = Instant.now();
        }
    }
}
