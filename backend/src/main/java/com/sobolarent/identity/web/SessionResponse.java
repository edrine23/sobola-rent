package com.sobolarent.identity.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sobolarent.identity.application.Session;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * What register, login, refresh and password change return. {@code refreshToken} is in the body
 * for mobile apps only; the web app gets it as an HttpOnly cookie, so it is absent here.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record SessionResponse(
        @Schema(description = "Send as `Authorization: Bearer …`. Lasts 15 minutes.")
        String accessToken,

        @Schema(example = "Bearer") String tokenType,
        Instant accessTokenExpiresAt,

        @Schema(description = "Mobile only (web: HttpOnly cookie). Store it securely; each refresh replaces it.")
        String refreshToken,

        @Schema(description = "When this device must sign in again, unless refreshed before.")
        Instant refreshTokenExpiresAt,

        AccountResponse user) {

    static SessionResponse of(Session session, boolean includeRefreshToken) {
        return new SessionResponse(
                session.accessToken(),
                "Bearer",
                session.accessTokenExpiresAt(),
                includeRefreshToken ? session.refreshToken() : null,
                session.refreshTokenExpiresAt(),
                AccountResponse.of(session.account()));
    }

    @Override
    public String toString() {
        return "SessionResponse[user=" + user.id() + ", tokens=***]";
    }
}
