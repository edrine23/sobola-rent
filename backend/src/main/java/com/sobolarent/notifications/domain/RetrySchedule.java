package com.sobolarent.notifications.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * What happens to a message after a failed attempt, or when the daily SMS cap holds it back.
 *
 * <ul>
 *   <li>A permanent failure, or the 8th failed attempt: FAILED.
 *   <li>Otherwise a retry after 30 s, 2 min, 10 min, 30 min, 1 h, 2 h, 4 h (the 7th wait is reused
 *       if ever needed), unless that retry would come at or after the message's expiry: then
 *       EXPIRED, because a message is never sent late.
 *   <li>Held back by the cap: postponed to the start of the next Kampala day (without using up an
 *       attempt), or EXPIRED if it would be stale by then.
 * </ul>
 */
public final class RetrySchedule {

    public static final int MAX_ATTEMPTS = 8;

    public static final List<Duration> BACKOFF = List.of(
            Duration.ofSeconds(30),
            Duration.ofMinutes(2),
            Duration.ofMinutes(10),
            Duration.ofMinutes(30),
            Duration.ofHours(1),
            Duration.ofHours(2),
            Duration.ofHours(4));

    private RetrySchedule() {}

    /** The outcome for a message that cannot go now. */
    public sealed interface Decision {}

    public record GiveUp() implements Decision {}

    public record Expire() implements Decision {}

    public record TryAgainAt(Instant at) implements Decision {}

    /**
     * @param attempts attempts made so far, the failed one included (1 after the first)
     */
    public static Decision afterFailure(boolean permanent, int attempts, Instant now, Instant expiresAt) {
        if (permanent || attempts >= MAX_ATTEMPTS) {
            return new GiveUp();
        }
        Duration wait = BACKOFF.get(Math.clamp(attempts - 1, 0, BACKOFF.size() - 1));
        Instant next = now.plus(wait);
        return next.isBefore(expiresAt) ? new TryAgainAt(next) : new Expire();
    }

    /** @param nextDayStarts the start of tomorrow in Kampala */
    public static Decision heldByDailyCap(Instant nextDayStarts, Instant expiresAt) {
        return nextDayStarts.isBefore(expiresAt) ? new TryAgainAt(nextDayStarts) : new Expire();
    }
}
