package com.sobolarent.platform.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Bucket4j token buckets kept in a bounded Caffeine cache. A bucket unused for an hour is
 * forgotten (it would be full again by then), so memory stays bounded however many clients come.
 *
 * <p>The capacity is part of the key: when an admin changes a limit, new buckets of the new size
 * are used from the next request on.
 */
@Component
class InMemoryRateLimiter implements RateLimiter {

    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .maximumSize(200_000)
            .expireAfterAccess(Duration.ofHours(1))
            .build();

    @Override
    public Decision tryAcquire(String key, int capacity, Duration period) {
        Bucket bucket = buckets.get(
                key + "#" + capacity + "/" + period.toSeconds(),
                k -> Bucket.builder()
                        // "Greedy" refill: requests drip back continuously (30 a minute = one every
                        // 2 seconds) instead of all at once when a window ends, which would allow a
                        // burst at the edge.
                        .addLimit(Bandwidth.builder()
                                .capacity(capacity)
                                .refillGreedy(capacity, period)
                                .build())
                        .build());
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        return probe.isConsumed()
                ? Decision.allow(probe.getRemainingTokens())
                : Decision.deny(Duration.ofNanos(probe.getNanosToWaitForRefill()));
    }
}
