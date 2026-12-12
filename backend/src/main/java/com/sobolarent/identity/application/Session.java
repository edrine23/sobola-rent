package com.sobolarent.identity.application;

import java.time.Instant;

/** A started or continued session. The raw refresh token appears here and nowhere else. */
public record Session(
        String accessToken,
        Instant accessTokenExpiresAt,
        String refreshToken,
        Instant refreshTokenExpiresAt,
        AccountSummary account) {

    @Override
    public String toString() {
        return "Session[account=" + account.id() + ", tokens=***]"; // never log tokens
    }
}
