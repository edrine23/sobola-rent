package com.sobolarent.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One 6-digit code that was sent. It lives at most {@code ttl}, allows a few wrong guesses, and
 * ends when used, when replaced by a newer code, after too many wrong guesses, or when the number
 * it went to is released. Only an HMAC of the code is stored.
 */
@Getter
@Entity
@Table(name = "verification_code")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VerificationCode {

    public enum EndReason {
        USED,
        REPLACED,
        TOO_MANY_ATTEMPTS,
        /** The number it was sent to was released from the account. */
        REVOKED
    }

    /** The outcome of presenting a code. */
    public enum Check {
        MATCH,
        WRONG,
        DEAD
    }

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, updatable = false)
    private VerificationPurpose purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, updatable = false)
    private DeliveryChannel channel;

    @Column(name = "target", nullable = false, updatable = false)
    private String target;

    @Column(name = "code_hash", nullable = false, updatable = false, columnDefinition = "bpchar(64)")
    private String codeHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason")
    private EndReason endReason;

    public VerificationCode(
            UUID id,
            UUID userId,
            VerificationPurpose purpose,
            DeliveryChannel channel,
            String target,
            String codeHash,
            Instant now,
            Duration ttl) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.purpose = Objects.requireNonNull(purpose, "purpose");
        this.channel = Objects.requireNonNull(channel, "channel");
        this.target = Objects.requireNonNull(target, "target");
        this.codeHash = Objects.requireNonNull(codeHash, "codeHash");
        this.createdAt = Objects.requireNonNull(now, "now");
        this.expiresAt = now.plus(Objects.requireNonNull(ttl, "ttl"));
    }

    public boolean isLive(Instant now) {
        return endedAt == null && now.isBefore(expiresAt);
    }

    /**
     * Compares in constant time. Each wrong guess is counted, and the last allowed one ends the
     * code, so a 6-digit code survives at most {@code maxAttempts} guesses (5 in a million).
     */
    public Check check(String presentedHash, Instant now, int maxAttempts) {
        if (!isLive(now)) {
            return Check.DEAD;
        }
        if (MessageDigest.isEqual(
                codeHash.getBytes(StandardCharsets.US_ASCII), presentedHash.getBytes(StandardCharsets.US_ASCII))) {
            return Check.MATCH;
        }
        attempts++;
        if (attempts >= maxAttempts) {
            end(EndReason.TOO_MANY_ATTEMPTS, now);
        }
        return Check.WRONG;
    }

    public void end(EndReason reason, Instant now) {
        if (endedAt == null) {
            this.endReason = Objects.requireNonNull(reason, "reason");
            this.endedAt = Objects.requireNonNull(now, "now");
        }
    }
}
