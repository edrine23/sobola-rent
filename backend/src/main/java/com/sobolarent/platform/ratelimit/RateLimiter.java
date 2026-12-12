package com.sobolarent.platform.ratelimit;

import java.time.Duration;

/**
 * Token buckets by key: each key gets {@code capacity} requests per {@code period}, refilled
 * gradually.
 *
 * <p>Today: {@link InMemoryRateLimiter}, counting in this server's memory. With several servers a
 * client would get the limit once per server; a shared implementation (Bucket4j's Redis backend)
 * then replaces this interface without touching callers.
 */
public interface RateLimiter {

    /** Takes one request from the bucket for {@code key}, creating it full on first use. */
    Decision tryAcquire(String key, int capacity, Duration period);

    record Decision(boolean allowed, long remaining, Duration retryAfter) {

        public static Decision allow(long remaining) {
            return new Decision(true, remaining, Duration.ZERO);
        }

        public static Decision deny(Duration retryAfter) {
            return new Decision(false, 0, retryAfter);
        }
    }
}
