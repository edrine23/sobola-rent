package com.sobolarent.notifications.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.notifications.domain.RetrySchedule.Expire;
import com.sobolarent.notifications.domain.RetrySchedule.GiveUp;
import com.sobolarent.notifications.domain.RetrySchedule.TryAgainAt;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Retries back off, stop after 8 attempts, and never deliver late. */
class RetryScheduleTest {

    private static final Instant NOW = Instant.parse("2026-12-29T08:00:00Z");
    private static final Instant IN_THREE_DAYS = NOW.plus(Duration.ofDays(3));

    @Test
    void temporaryFailuresBackOff() {
        assertThat(RetrySchedule.afterFailure(false, 1, NOW, IN_THREE_DAYS))
                .isEqualTo(new TryAgainAt(NOW.plusSeconds(30)));
        assertThat(RetrySchedule.afterFailure(false, 2, NOW, IN_THREE_DAYS))
                .isEqualTo(new TryAgainAt(NOW.plus(Duration.ofMinutes(2))));
        assertThat(RetrySchedule.afterFailure(false, 7, NOW, IN_THREE_DAYS))
                .isEqualTo(new TryAgainAt(NOW.plus(Duration.ofHours(4))));
    }

    @Test
    void thePermanentOrTheEighthFailureGivesUp() {
        assertThat(RetrySchedule.afterFailure(true, 1, NOW, IN_THREE_DAYS)).isEqualTo(new GiveUp());
        assertThat(RetrySchedule.afterFailure(false, RetrySchedule.MAX_ATTEMPTS, NOW, IN_THREE_DAYS))
                .isEqualTo(new GiveUp());
    }

    @Test
    void aRetryAtOrAfterTheExpiryExpiresInstead() {
        assertThat(RetrySchedule.afterFailure(false, 1, NOW, NOW.plusSeconds(20)))
                .isEqualTo(new Expire());
        assertThat(RetrySchedule.afterFailure(false, 1, NOW, NOW.plusSeconds(30)))
                .isEqualTo(new Expire());
        assertThat(RetrySchedule.afterFailure(false, 1, NOW, NOW.plusSeconds(31)))
                .isEqualTo(new TryAgainAt(NOW.plusSeconds(30)));
    }

    @Test
    void theDailyCapPostponesToTomorrowUnlessStaleByThen() {
        Instant tomorrow = Instant.parse("2026-12-29T21:00:00Z"); // midnight in Kampala

        assertThat(RetrySchedule.heldByDailyCap(tomorrow, tomorrow.plusSeconds(1)))
                .isEqualTo(new TryAgainAt(tomorrow));
        assertThat(RetrySchedule.heldByDailyCap(tomorrow, tomorrow)).isEqualTo(new Expire());
    }
}
