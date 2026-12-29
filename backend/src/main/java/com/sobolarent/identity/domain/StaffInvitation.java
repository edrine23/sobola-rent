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
 * An invitation to set the first password of a staff account. Usable once, for 72 hours; only the
 * SHA-256 of its token is stored.
 */
@Getter
@Entity
@Table(name = "staff_invitation")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StaffInvitation {

    public static final Duration TTL = Duration.ofHours(72);

    public enum EndReason {
        ACCEPTED,
        /** A newer invitation was sent. */
        REPLACED,
        /** The account was deactivated. */
        REVOKED
    }

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false, updatable = false, columnDefinition = "bpchar(64)")
    private String tokenHash;

    @Column(name = "invited_by", nullable = false, updatable = false)
    private UUID invitedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason")
    private EndReason endReason;

    public StaffInvitation(UUID id, UUID userId, String tokenHash, UUID invitedBy, Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.invitedBy = Objects.requireNonNull(invitedBy, "invitedBy");
        this.createdAt = Objects.requireNonNull(now, "now");
        this.expiresAt = now.plus(TTL);
    }

    public boolean isUsable(Instant now) {
        return endedAt == null && now.isBefore(expiresAt);
    }

    public void end(EndReason reason, Instant now) {
        if (endedAt == null) {
            this.endReason = Objects.requireNonNull(reason, "reason");
            this.endedAt = Objects.requireNonNull(now, "now");
        }
    }
}
