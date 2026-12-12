package com.sobolarent.platform.support;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/**
 * Time-ordered UUIDs (RFC 9562 version 7): 48 bits of Unix milliseconds, then random bits.
 *
 * <p>Newer ids sort after older ones, so database index inserts land at the end instead of on
 * random pages, and ids reveal nothing but their creation time. JPA entities get the same format
 * from Hibernate ({@code @UuidGenerator(style = VERSION_7)}); this is for rows inserted with plain
 * SQL, such as the audit log. Two ids made in the same millisecond have no guaranteed order.
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7() {}

    /** @param now from {@code BusinessClock.now()}, so tests control the timestamp */
    public static UUID generate(Instant now) {
        long millis = now.toEpochMilli();
        long randomA = RANDOM.nextInt() & 0x0FFFL; // 12 bits
        long randomB = RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL; // 62 bits
        long mostSignificant = (millis << 16) | 0x7000L | randomA; // version 7
        long leastSignificant = 0x8000000000000000L | randomB; // IETF variant (10xx)
        return new UUID(mostSignificant, leastSignificant);
    }
}
