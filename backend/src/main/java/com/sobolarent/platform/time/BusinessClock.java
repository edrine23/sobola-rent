package com.sobolarent.platform.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * The only place application code asks "what time is it" or "what day is it" ({@code
 * ApplicationArchitectureTest} forbids {@code Instant.now()} and friends everywhere else).
 *
 * <ul>
 *   <li>Instants are UTC, from an injected {@link Clock}, so tests control time.
 *   <li>Dates follow the business zone, Africa/Kampala: "today", "due this week" and billing days
 *       are Kampala days, whatever zone the server runs in.
 * </ul>
 */
public class BusinessClock {

    private final Clock clock;
    private final ZoneId zone;

    public BusinessClock(Clock clock, ZoneId zone) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    /** The underlying UTC clock, for libraries that take a {@link Clock}. */
    public Clock clock() {
        return clock;
    }

    public ZoneId zone() {
        return zone;
    }

    public Instant now() {
        return clock.instant();
    }

    /** Today's date in Kampala. */
    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), zone);
    }

    /** The Kampala date on which the given instant falls. */
    public LocalDate toBusinessDate(Instant instant) {
        return LocalDate.ofInstant(instant, zone);
    }

    /** The instant at which the given Kampala date starts (midnight in Kampala). */
    public Instant startOfDay(LocalDate date) {
        return date.atStartOfDay(zone).toInstant();
    }
}
