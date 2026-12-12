package com.sobolarent.identity.application;

import java.time.Instant;
import java.util.UUID;

/** One signed-in device, as the owner sees it in "my sessions". The id is the session (family) id. */
public record SessionInfo(
        UUID id,
        Instant startedAt,
        Instant lastActiveAt,
        Instant expiresAt,
        String clientPlatform,
        String userAgent,
        String ipAddress) {}
