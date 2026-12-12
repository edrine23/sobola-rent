package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.RefreshTokenRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ends one of MY sessions ("sign out my old phone"). Someone else's session id answers "not found",
 * exactly like an unknown one, so ids cannot be probed. That device's access token lives on for at
 * most 15 minutes.
 */
@Component
public class EndMySession {

    private final RefreshTokenRepository refreshTokens;
    private final SessionIssuer sessions;
    private final CurrentUser currentUser;

    EndMySession(RefreshTokenRepository refreshTokens, SessionIssuer sessions, CurrentUser currentUser) {
        this.refreshTokens = refreshTokens;
        this.sessions = sessions;
        this.currentUser = currentUser;
    }

    @Transactional
    public void handle(UUID sessionId) {
        UUID me = currentUser.require().id();
        if (!refreshTokens.existsByFamilyIdAndUserIdAndRevokedAtIsNull(sessionId, me)) {
            throw new ApiException.NotFound(IdentityErrorCode.SESSION_NOT_FOUND, "No such active session.");
        }
        sessions.end(sessionId, RefreshToken.RevokedReason.LOGOUT);
    }
}
