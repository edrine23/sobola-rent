package com.sobolarent.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Failed sign-in bookkeeping for ONE typed identifier (hashed), whether or not an account exists
 * for it. Progressive, never permanent:
 *
 * <ul>
 *   <li>{@code maxFailures} failures within {@code window} lock the identifier for {@code baseLock};
 *   <li>each consecutive lockout doubles the length, up to {@code maxLock};
 *   <li>after {@code forgiveAfter} without a new lockout the doubling starts over;
 *   <li>a successful sign-in clears everything (the row is deleted).
 * </ul>
 *
 * A permanent lock would let anyone lock a victim out for good just by typing wrong passwords.
 */
@Getter
@Entity
@Table(name = "login_throttle")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoginThrottle {

    public record Policy(
            int maxFailures, Duration window, Duration baseLock, Duration maxLock, Duration forgiveAfter) {}

    @Id
    @Column(name = "identifier_hash", nullable = false, updatable = false, columnDefinition = "bpchar(64)")
    private String identifierHash;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "window_started", nullable = false)
    private Instant windowStarted;

    @Column(name = "lock_count", nullable = false)
    private int lockCount;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    public LoginThrottle(String identifierHash, Instant now) {
        this.identifierHash = Objects.requireNonNull(identifierHash, "identifierHash");
        this.windowStarted = Objects.requireNonNull(now, "now");
    }

    /** How long sign-in stays refused, if it is refused right now. */
    public Optional<Duration> remainingLock(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil)
                ? Optional.of(Duration.between(now, lockedUntil))
                : Optional.empty();
    }

    /** @return true when THIS failure started a lockout */
    public boolean recordFailure(Instant now, Policy policy) {
        if (lockedUntil != null && !now.isBefore(lockedUntil.plus(policy.forgiveAfter()))) {
            lockCount = 0; // a long quiet period: start the doubling over
        }
        if (!now.isBefore(windowStarted.plus(policy.window()))) {
            failedAttempts = 0;
            windowStarted = now;
        }
        failedAttempts++;
        if (failedAttempts < policy.maxFailures()) {
            return false;
        }
        lockCount++;
        lockedUntil = now.plus(lockDuration(lockCount, policy));
        failedAttempts = 0;
        windowStarted = now;
        return true;
    }

    static Duration lockDuration(int lockNumber, Policy policy) {
        int doublings = Math.min(lockNumber - 1, 20); // 2^20 is far beyond any cap; avoids overflow
        Duration doubled = policy.baseLock().multipliedBy(1L << doublings);
        return doubled.compareTo(policy.maxLock()) > 0 ? policy.maxLock() : doubled;
    }
}
