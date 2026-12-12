package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.RefreshTokenRepository;
import com.sobolarent.platform.support.TokenHasher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ends THIS device's session. Idempotent: signing out twice, or with an unknown or expired token,
 * still succeeds, because what the client wants (no session) already holds.
 *
 * <p>The current access token stays valid until it expires (at most 15 minutes); clients discard
 * it. "Log out everywhere" cuts every token.
 */
@Component
public class SignOut {

    private final RefreshTokenRepository refreshTokens;
    private final SessionIssuer sessions;

    SignOut(RefreshTokenRepository refreshTokens, SessionIssuer sessions) {
        this.refreshTokens = refreshTokens;
        this.sessions = sessions;
    }

    @Transactional
    public void handle(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokens
                .findByTokenHash(TokenHasher.hash(rawRefreshToken))
                .filter(token -> token.getRevokedAt() == null)
                .ifPresent(token -> sessions.end(token.getFamilyId(), RefreshToken.RevokedReason.LOGOUT));
    }
}
