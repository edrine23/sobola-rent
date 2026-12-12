package com.sobolarent.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class LoginThrottleTest {

    private static final LoginThrottle.Policy POLICY = new LoginThrottle.Policy(
            5, Duration.ofMinutes(15), Duration.ofMinutes(15), Duration.ofMinutes(60), Duration.ofHours(24));
    private static final Instant T0 = Instant.parse("2026-12-12T08:00:00Z");

    private static Instant failFiveTimes(LoginThrottle throttle, Instant from) {
        Instant at = from;
        for (int i = 0; i < 5; i++) {
            throttle.recordFailure(at, POLICY);
            at = at.plusSeconds(1);
        }
        return at.minusSeconds(1);
    }

    @Test
    void theFifthFailureWithinTheWindowLocksForFifteenMinutes() {
        LoginThrottle throttle = new LoginThrottle("h", T0);
        for (int i = 0; i < 4; i++) {
            assertThat(throttle.recordFailure(T0.plusSeconds(i), POLICY)).isFalse();
        }
        assertThat(throttle.remainingLock(T0.plusSeconds(4))).isEmpty();

        assertThat(throttle.recordFailure(T0.plusSeconds(4), POLICY)).isTrue();

        assertThat(throttle.remainingLock(T0.plusSeconds(4))).contains(Duration.ofMinutes(15));
        assertThat(throttle.remainingLock(T0.plusSeconds(4).plus(Duration.ofMinutes(15))))
                .isEmpty();
    }

    @Test
    void failuresSpreadBeyondTheWindowNeverLock() {
        LoginThrottle throttle = new LoginThrottle("h", T0);
        for (int i = 0; i < 10; i++) {
            assertThat(throttle.recordFailure(T0.plus(Duration.ofMinutes(16L * i)), POLICY))
                    .isFalse();
        }
    }

    @Test
    void lockoutsInARowDoubleUpToTheCap() {
        assertThat(LoginThrottle.lockDuration(1, POLICY)).isEqualTo(Duration.ofMinutes(15));
        assertThat(LoginThrottle.lockDuration(2, POLICY)).isEqualTo(Duration.ofMinutes(30));
        assertThat(LoginThrottle.lockDuration(3, POLICY)).isEqualTo(Duration.ofMinutes(60));
        assertThat(LoginThrottle.lockDuration(4, POLICY)).isEqualTo(Duration.ofMinutes(60));
        assertThat(LoginThrottle.lockDuration(500, POLICY)).isEqualTo(Duration.ofMinutes(60));
    }

    @Test
    void aSecondLockoutLastsLongerAndADayOfQuietStartsOver() {
        LoginThrottle throttle = new LoginThrottle("h", T0);
        Instant firstLock = failFiveTimes(throttle, T0);
        Instant afterFirst = firstLock.plus(Duration.ofMinutes(15));
        Instant secondLock = failFiveTimes(throttle, afterFirst);
        assertThat(throttle.remainingLock(secondLock)).contains(Duration.ofMinutes(30));

        Instant nextDay = secondLock.plus(Duration.ofMinutes(30)).plus(Duration.ofHours(24));
        Instant thirdLock = failFiveTimes(throttle, nextDay);

        assertThat(throttle.remainingLock(thirdLock)).contains(Duration.ofMinutes(15));
    }
}
