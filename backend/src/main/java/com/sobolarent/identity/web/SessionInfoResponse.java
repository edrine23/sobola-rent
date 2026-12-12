package com.sobolarent.identity.web;

import com.sobolarent.identity.application.SessionInfo;
import java.time.Instant;
import java.util.UUID;

/** One signed-in device. {@code id} is what {@code DELETE /me/sessions/{id}} takes. */
record SessionInfoResponse(
        UUID id,
        Instant startedAt,
        Instant lastActiveAt,
        Instant expiresAt,
        String clientPlatform,
        String userAgent,
        String ipAddress) {

    static SessionInfoResponse of(SessionInfo session) {
        return new SessionInfoResponse(
                session.id(),
                session.startedAt(),
                session.lastActiveAt(),
                session.expiresAt(),
                session.clientPlatform(),
                session.userAgent(),
                session.ipAddress());
    }
}
