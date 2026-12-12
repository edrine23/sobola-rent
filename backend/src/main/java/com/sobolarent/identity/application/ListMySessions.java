package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.RefreshToken;
import com.sobolarent.identity.domain.RefreshTokenRepository;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The signed-in user's live sessions (devices), most recently active first. */
@Component
public class ListMySessions {

    private final RefreshTokenRepository refreshTokens;
    private final CurrentUser currentUser;
    private final BusinessClock clock;

    ListMySessions(RefreshTokenRepository refreshTokens, CurrentUser currentUser, BusinessClock clock) {
        this.refreshTokens = refreshTokens;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<SessionInfo> handle() {
        UUID me = currentUser.require().id();
        // The newest live token of each family describes that device's latest activity.
        Map<UUID, RefreshToken> latestByFamily = new LinkedHashMap<>();
        for (RefreshToken token : refreshTokens.findLiveByUser(me, clock.now())) {
            latestByFamily.merge(
                    token.getFamilyId(), token, (a, b) -> a.getIssuedAt().isAfter(b.getIssuedAt()) ? a : b);
        }
        return latestByFamily.values().stream()
                .map(token -> new SessionInfo(
                        token.getFamilyId(),
                        token.getSessionStartedAt(),
                        token.getIssuedAt(),
                        token.getExpiresAt(),
                        token.getClientPlatform(),
                        token.getUserAgent(),
                        token.getIpAddress()))
                .sorted(Comparator.comparing(SessionInfo::lastActiveAt).reversed())
                .toList();
    }
}
