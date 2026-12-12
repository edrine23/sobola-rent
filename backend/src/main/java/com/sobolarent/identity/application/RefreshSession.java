package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentityProperties;
import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.RefreshTokenRepository;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.platform.time.BusinessClock;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exchanges a refresh token for a new token pair (rotation):
 *
 * <ul>
 *   <li>the current token: rotate it and issue its successor;
 *   <li>rotated less than the grace period ago (a retry, two tabs): tolerated, another successor;
 *   <li>rotated longer ago: someone kept a copy. The whole session is revoked and audited;
 *   <li>expired, revoked, unknown, or the account cannot sign in: refused.
 * </ul>
 *
 * <p>{@code noRollbackFor}: refusing a reused token THROWS, but the revocation and its audit entry
 * must still commit, or the copied token would keep working.
 */
@Component
public class RefreshSession {

    public static final String AUDIT_REUSE = "auth.refresh_token_reused";

    private final RefreshTokenRepository refreshTokens;
    private final UserRepository users;
    private final SessionIssuer sessions;
    private final AuditTrail auditTrail;
    private final IdentityProperties properties;
    private final BusinessClock clock;

    RefreshSession(
            RefreshTokenRepository refreshTokens,
            UserRepository users,
            SessionIssuer sessions,
            AuditTrail auditTrail,
            IdentityProperties properties,
            BusinessClock clock) {
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.sessions = sessions;
        this.auditTrail = auditTrail;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(noRollbackFor = ApiException.Unauthenticated.class)
    public Session handle(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw invalid();
        }
        RefreshToken presented =
                refreshTokens.findByTokenHash(TokenHasher.hash(rawRefreshToken)).orElseThrow(RefreshSession::invalid);
        switch (presented.classify(clock.now(), properties.refreshReuseGrace())) {
            case DEAD -> throw invalid();
            case REUSED -> {
                sessions.end(presented.getFamilyId(), RefreshToken.RevokedReason.REUSE_DETECTED);
                auditTrail.record(
                        Actor.user(presented.getUserId()),
                        AUDIT_REUSE,
                        "SESSION",
                        presented.getFamilyId().toString(),
                        Map.of("rotatedAt", String.valueOf(presented.getRotatedAt())));
                throw invalid();
            }
            case VALID -> presented.rotate(clock.now());
            case WITHIN_GRACE -> {}
        }
        User user = users.findWithRolesById(presented.getUserId())
                .filter(candidate -> candidate.getStatus().canSignIn())
                .orElseThrow(RefreshSession::invalid);
        return sessions.continueSession(user, presented);
    }

    private static ApiException invalid() {
        return new ApiException.Unauthenticated(
                IdentityErrorCode.AUTH_REFRESH_TOKEN_INVALID, "The session has ended. Please sign in again.");
    }
}
