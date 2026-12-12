package com.sobolarent.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.platform.settings.SettingDefinition;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class InMemoryRateLimiterTest {

    private final InMemoryRateLimiter limiter = new InMemoryRateLimiter();

    @Test
    void allowsUpToTheCapacityThenSaysHowLongToWait() {
        Duration minute = Duration.ofMinutes(1);
        assertThat(limiter.tryAcquire("login:10.0.0.1", 3, minute).remaining()).isEqualTo(2);
        assertThat(limiter.tryAcquire("login:10.0.0.1", 3, minute).allowed()).isTrue();
        assertThat(limiter.tryAcquire("login:10.0.0.1", 3, minute).allowed()).isTrue();

        RateLimiter.Decision refused = limiter.tryAcquire("login:10.0.0.1", 3, minute);
        assertThat(refused.allowed()).isFalse();
        // 3 a minute refill one every 20 seconds.
        assertThat(refused.retryAfter()).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(20));
    }

    @Test
    void countsEachClientSeparately() {
        Duration minute = Duration.ofMinutes(1);
        limiter.tryAcquire("login:10.0.0.1", 1, minute);
        assertThat(limiter.tryAcquire("login:10.0.0.1", 1, minute).allowed()).isFalse();
        assertThat(limiter.tryAcquire("login:10.0.0.2", 1, minute).allowed()).isTrue();
    }

    @Test
    void aChangedLimitTakesEffectAtOnce() {
        Duration minute = Duration.ofMinutes(1);
        limiter.tryAcquire("login:10.0.0.1", 1, minute);
        assertThat(limiter.tryAcquire("login:10.0.0.1", 1, minute).allowed()).isFalse();
        assertThat(limiter.tryAcquire("login:10.0.0.1", 5, minute).allowed()).isTrue();
    }

    @Test
    void policiesRefuseBadNamesPatternsAndPeriods() {
        SettingDefinition<Integer> limit = SettingDefinition.integer("TEST_LIMIT", 5, 1, 10, "test");
        assertThatThrownBy(() -> new RateLimitPolicy("Login", HttpMethod.POST, "/x", limit, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitPolicy("login", HttpMethod.POST, "/x", limit, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
