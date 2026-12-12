package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.CredentialRepository;
import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Log out everywhere": every session ends, this one included. Refresh tokens are revoked, and the
 * account's token cut-off moves to now, so live access tokens stop working too (at once on this
 * server, within the 60-second user cache elsewhere).
 */
@Component
public class LogOutEverywhere {

    public static final String AUDIT_ACTION = "auth.logged_out_everywhere";

    private final CredentialRepository credentials;
    private final SessionIssuer sessions;
    private final AuthenticatedUserCache userCache;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    LogOutEverywhere(
            CredentialRepository credentials,
            SessionIssuer sessions,
            AuthenticatedUserCache userCache,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.credentials = credentials;
        this.sessions = sessions;
        this.userCache = userCache;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    @Transactional
    public void handle() {
        UUID me = currentUser.require().id();
        credentials.findById(me).orElseThrow().cutOffTokens(clock.now());
        sessions.endAll(me, RefreshToken.RevokedReason.LOGOUT_ALL);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", me.toString(), Map.of());
        userCache.evictAfterCommit(me);
    }
}
