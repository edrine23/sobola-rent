package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Lifts a suspension. The person signs in again; their old sessions stay ended. */
@Component
public class ReactivateUser {

    public static final String AUDIT_ACTION = "user.reactivated";

    private final AccountAuthority authority;
    private final AuthenticatedUserCache userCache;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    ReactivateUser(
            AccountAuthority authority,
            AuthenticatedUserCache userCache,
            CurrentUser currentUser,
            AuditTrail auditTrail) {
        this.authority = authority;
        this.userCache = userCache;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public void handle(UUID userId, String reason) {
        User target = authority.requireManageable(currentUser.require().id(), userId);
        if (!target.reactivate()) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.ACCOUNT_STATUS_CONFLICT,
                    "Only a suspended account can be reactivated (it is " + target.getStatus() + ").");
        }
        userCache.evictAfterCommit(userId);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", userId.toString(), Map.of("reason", reason));
    }
}
