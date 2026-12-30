package com.sobolarent.legal.domain;

import java.time.Instant;

/** One consent decision as recorded. */
public record ConsentRecord(
        ConsentType type,
        boolean granted,
        Instant recordedAt,
        String source,
        String ipAddress,
        String clientPlatform) {}
