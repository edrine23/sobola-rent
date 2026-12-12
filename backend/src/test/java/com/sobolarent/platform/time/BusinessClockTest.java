package com.sobolarent.platform.time;

import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.testsupport.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class BusinessClockTest {

    private final MutableClock utc = MutableClock.at("2026-03-31T20:59:59Z");
    private final BusinessClock clock = new BusinessClock(utc, TimeProperties.DEFAULT_ZONE);

    @Test
    void todayIsTheKampalaDateNotTheUtcDate() {
        // Kampala is UTC+3: 20:59:59 UTC is 23:59:59 in Kampala, still 31 March.
        assertThat(clock.today()).isEqualTo(LocalDate.of(2026, 3, 31));

        // One second later it is midnight in Kampala and already 1 April, while UTC is still 31 March.
        utc.advance(Duration.ofSeconds(1));
        assertThat(clock.today()).isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @Test
    void startOfDayIsKampalaMidnight() {
        assertThat(clock.startOfDay(LocalDate.of(2026, 4, 1))).isEqualTo(Instant.parse("2026-03-31T21:00:00Z"));
        assertThat(clock.toBusinessDate(Instant.parse("2026-03-31T21:00:00Z"))).isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @Test
    void nowFollowsTheInjectedClock() {
        assertThat(clock.now()).isEqualTo(Instant.parse("2026-03-31T20:59:59Z"));
    }

    @Test
    void theBusinessZoneDefaultsToKampala() {
        assertThat(new TimeProperties(null).businessZone()).hasToString("Africa/Kampala");
    }
}
