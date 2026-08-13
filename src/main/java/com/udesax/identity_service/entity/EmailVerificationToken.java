package com.udesax.identity_service.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "email_verification_tokens")
@Getter
@NoArgsConstructor
public class EmailVerificationToken {
    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, unique = true)
    private String token;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private boolean used;

    public static EmailVerificationToken create(User user, String token) {
        Instant now = Instant.now();
        return create(user, token, now, now.plus(24, ChronoUnit.HOURS));
    }

    public static EmailVerificationToken create(User user, String token,
            Instant createdAt, Instant expiresAt) {
        EmailVerificationToken result = new EmailVerificationToken();
        result.user = user;
        result.token = token;
        result.createdAt = createdAt;
        result.expiresAt = expiresAt;
        return result;
    }

    public boolean isExpired() {
        return !expiresAt.isAfter(Instant.now());
    }

    public void markAsUsed() {
        used = true;
    }
}
