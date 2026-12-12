package com.sobolarent.identity.application;

import com.sobolarent.identity.config.IdentitySettings;
import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.RefreshTokenRepository;
import com.sobolarent.identity.domain.SessionLifetime;
import com.sobolarent.identity.domain.User;
import com.sobolarent.platform.audit.RequestMetadata;
import com.sobolarent.platform.security.AccessTokenIssuer;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.support.TokenGenerator;
import com.sobolarent.platform.support.TokenHasher;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues the token pair of a session: a 15-minute access token (JWT) and an opaque refresh token,
 * stored only as its hash. Runs inside the calling use case's transaction.
 */
@Component
class SessionIssuer {

    private final RefreshTokenRepository refreshTokens;
    private final AccessTokenIssuer accessTokens;
    private final Settings settings;
    private final BusinessClock clock;

    SessionIssuer(
            RefreshTokenRepository refreshTokens,
            AccessTokenIssuer accessTokens,
            Settings settings,
            BusinessClock clock) {
        this.refreshTokens = refreshTokens;
        this.accessTokens = accessTokens;
        this.settings = settings;
        this.clock = clock;
    }

    /** A new sign-in: a new family (device session). Call with the user's roles loaded. */
    @Transactional(propagation = Propagation.MANDATORY)
    Session start(User user) {
        Instant now = clock.now();
        Session session = issue(user, UUID.randomUUID(), now, now);
        enforceSessionLimit(user.getId(), now);
        return session;
    }

    /**
     * At most N live sessions per account: a new sign-in beyond that ends the least recently used
     * ones. Bounds the damage of a leaked password used to farm sessions, and the table's size.
     */
    private void enforceSessionLimit(UUID userId, Instant now) {
        Map<UUID, Instant> lastActive = new HashMap<>();
        for (RefreshToken token : refreshTokens.findLiveByUser(userId, now)) {
            lastActive.merge(token.getFamilyId(), token.getIssuedAt(), (a, b) -> a.isAfter(b) ? a : b);
        }
        int excess = lastActive.size() - settings.get(IdentitySettings.MAX_SESSIONS_PER_USER);
        lastActive.entrySet().stream()
                .sorted(Map.Entry.comparingByValue())
                .limit(Math.max(excess, 0))
                .forEach(oldest -> end(oldest.getKey(), RefreshToken.RevokedReason.SESSION_LIMIT));
    }

    /** A refresh: the next token of the same family, which keeps its original start. */
    @Transactional(propagation = Propagation.MANDATORY)
    Session continueSession(User user, RefreshToken previous) {
        return issue(user, previous.getFamilyId(), previous.getSessionStartedAt(), clock.now());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void end(UUID familyId, RefreshToken.RevokedReason reason) {
        refreshTokens.revokeFamily(familyId, clock.now(), reason);
    }

    /** Ends every session of the user. Cutting off their live access tokens is the caller's job. */
    @Transactional(propagation = Propagation.MANDATORY)
    void endAll(UUID userId, RefreshToken.RevokedReason reason) {
        refreshTokens.revokeAllOfUser(userId, clock.now(), reason);
    }

    SessionLifetime lifetimeFor(User user) {
        return user.isStaff()
                ? new SessionLifetime(
                        Duration.ofHours(settings.get(IdentitySettings.STAFF_SESSION_IDLE_HOURS)),
                        Duration.ofDays(settings.get(IdentitySettings.STAFF_SESSION_MAX_DAYS)))
                : new SessionLifetime(
                        Duration.ofDays(settings.get(IdentitySettings.MEMBER_SESSION_IDLE_DAYS)),
                        Duration.ofDays(settings.get(IdentitySettings.MEMBER_SESSION_MAX_DAYS)));
    }

    private Session issue(User user, UUID familyId, Instant sessionStartedAt, Instant now) {
        Instant expiresAt = lifetimeFor(user).expiryOfTokenIssuedAt(now, sessionStartedAt);
        RequestMetadata origin = RequestMetadata.current();
        String raw = TokenGenerator.newToken();
        refreshTokens.save(new RefreshToken(
                UuidV7.generate(now),
                user.getId(),
                familyId,
                TokenHasher.hash(raw),
                sessionStartedAt,
                now,
                expiresAt,
                origin.clientPlatform(),
                origin.userAgent(),
                origin.ipAddress()));
        AccessTokenIssuer.IssuedAccessToken access = accessTokens.issue(user.getId());
        return new Session(access.value(), access.expiresAt(), raw, expiresAt, AccountSummary.of(user));
    }
}
