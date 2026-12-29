package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.time.BusinessClock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ends every session of another account, as a staff action: refresh tokens are revoked and the token
 * cut-off moves to now, so live access tokens stop too (otherwise a later reactivation would bring
 * them back to life).
 */
@Component
class AccountSessions {

    private final CredentialRepository credentials;
    private final SessionIssuer sessions;
    private final AuthenticatedUserCache userCache;
    private final BusinessClock clock;

    AccountSessions(
            CredentialRepository credentials,
            SessionIssuer sessions,
            AuthenticatedUserCache userCache,
            BusinessClock clock) {
        this.credentials = credentials;
        this.sessions = sessions;
        this.userCache = userCache;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void endAll(UUID userId) {
        // An invited account has no credential yet, and no sessions either.
        credentials.findById(userId).ifPresent(credential -> credential.cutOffTokens(clock.now()));
        sessions.endAll(userId, RefreshToken.RevokedReason.ADMIN);
        userCache.evictAfterCommit(userId);
    }
}
