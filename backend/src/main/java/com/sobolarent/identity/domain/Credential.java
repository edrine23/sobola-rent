package com.sobolarent.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * How a user proves who they are. One row per user, keyed by the user's id. Kept apart from
 * {@link User} so the hash is only ever loaded by the code that checks it.
 */
@Getter
@Entity
@Table(name = "credential")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Credential {

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "password_changed_at", nullable = false)
    private Instant passwordChangedAt;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;

    @Column(name = "tokens_valid_after")
    private Instant tokensValidAfter;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public Credential(UUID userId, String passwordHash, Instant now, boolean mustChangePassword) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
        this.passwordChangedAt = Objects.requireNonNull(now, "now");
        this.mustChangePassword = mustChangePassword;
    }

    /** Every access token issued before {@code now} stops working (within the 60 s user cache). */
    public void cutOffTokens(Instant now) {
        this.tokensValidAfter = Objects.requireNonNull(now, "now");
    }

    /** A new password. It also satisfies a forced password change. */
    public void changePassword(String newHash, Instant now) {
        this.passwordHash = Objects.requireNonNull(newHash, "newHash");
        this.passwordChangedAt = Objects.requireNonNull(now, "now");
        this.mustChangePassword = false;
    }

    /** A stronger hash of the SAME password (the encoder was upgraded); not a password change. */
    public void upgradeHash(String newHash) {
        this.passwordHash = Objects.requireNonNull(newHash, "newHash");
    }
}
