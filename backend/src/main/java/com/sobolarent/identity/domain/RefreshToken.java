package com.sobolarent.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One issued refresh token. The tokens of one sign-in form a "family" (one device session): each
 * refresh rotates the current token and adds its successor to the family.
 *
 * <p>The raw token is shown to the client once and never stored; {@link #tokenHash} is its SHA-256.
 */
@Getter
@Entity
@Table(name = "refresh_token")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {

    public enum RevokedReason {
        LOGOUT,
        LOGOUT_ALL,
        REUSE_DETECTED,
        SESSION_LIMIT,
        ADMIN,
        PASSWORD_CHANGED,
        CONTACT_CHANGED
    }

    /** What presenting this token right now means. */
    public enum Use {
        /** The current token: rotate it. */
        VALID,
        /** Rotated a moment ago (a retry, or two tabs refreshing together): tolerated. */
        WITHIN_GRACE,
        /** Rotated long ago and presented again: someone kept a copy. Revoke the family. */
        REUSED,
        /** Expired or revoked. */
        DEAD
    }

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false, updatable = false, columnDefinition = "bpchar(64)")
    private String tokenHash;

    @Column(name = "session_started_at", nullable = false, updatable = false)
    private Instant sessionStartedAt;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "rotated_at")
    private Instant rotatedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "revoked_reason")
    private RevokedReason revokedReason;

    @Column(name = "client_platform", updatable = false)
    private String clientPlatform;

    @Column(name = "user_agent", updatable = false)
    private String userAgent;

    @Column(name = "ip_address", updatable = false)
    private String ipAddress;

    public RefreshToken(
            UUID id,
            UUID userId,
            UUID familyId,
            String tokenHash,
            Instant sessionStartedAt,
            Instant issuedAt,
            Instant expiresAt,
            String clientPlatform,
            String userAgent,
            String ipAddress) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.familyId = Objects.requireNonNull(familyId, "familyId");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.sessionStartedAt = Objects.requireNonNull(sessionStartedAt, "sessionStartedAt");
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(issuedAt)) {
            throw new IllegalArgumentException("A refresh token must expire after it is issued");
        }
        this.clientPlatform = clientPlatform;
        this.userAgent = userAgent;
        this.ipAddress = ipAddress;
    }

    public Use classify(Instant now, Duration grace) {
        if (revokedAt != null || !now.isBefore(expiresAt)) {
            return Use.DEAD;
        }
        if (rotatedAt == null) {
            return Use.VALID;
        }
        return now.isAfter(rotatedAt.plus(grace)) ? Use.REUSED : Use.WITHIN_GRACE;
    }

    /** Marks this token as exchanged. Its successor is a new row in the same family. */
    public void rotate(Instant now) {
        if (rotatedAt == null) {
            rotatedAt = Objects.requireNonNull(now, "now");
        }
    }
}
