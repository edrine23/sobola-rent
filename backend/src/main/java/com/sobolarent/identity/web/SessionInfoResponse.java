package com.sobolarent.identity.web;

import com.sobolarent.identity.application.SessionInfo;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** One signed-in device. {@code id} is what {@code DELETE /me/sessions/{id}} takes. */
record SessionInfoResponse(
        @Schema(description = "The session id for `DELETE /api/v1/me/sessions/{id}`")
        UUID id,

        Instant startedAt,
        Instant lastActiveAt,
        Instant expiresAt,
        @Schema(example = "ANDROID") String clientPlatform,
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
