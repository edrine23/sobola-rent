package com.sobolarent.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * How long a session (a family of refresh tokens) may live. Two limits:
 *
 * <ul>
 *   <li><b>idle</b>: each refresh token expires this long after it is issued, so a device left
 *       unused that long is signed out;
 *   <li><b>maximum</b>: no token outlives the session's start plus this, so everyone signs in
 *       again regularly even when the app is used every day.
 * </ul>
 */
public record SessionLifetime(Duration idle, Duration maximum) {

    public SessionLifetime {
        Objects.requireNonNull(idle, "idle");
        Objects.requireNonNull(maximum, "maximum");
        if (idle.isNegative() || idle.isZero() || maximum.compareTo(idle) < 0) {
            throw new IllegalArgumentException("A session needs 0 < idle <= maximum: " + idle + ", " + maximum);
        }
    }

    /** When a token issued now, in a session that began at {@code sessionStartedAt}, expires. */
    public Instant expiryOfTokenIssuedAt(Instant issuedAt, Instant sessionStartedAt) {
        Instant idleEnd = issuedAt.plus(idle);
        Instant sessionEnd = sessionStartedAt.plus(maximum);
        return idleEnd.isBefore(sessionEnd) ? idleEnd : sessionEnd;
    }
}
