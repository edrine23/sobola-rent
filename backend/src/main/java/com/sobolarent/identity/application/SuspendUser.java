package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Blocks an active account (fraud, abuse): every session ends at once. Reversible by reactivation. */
@Component
public class SuspendUser {

    public static final String AUDIT_ACTION = "user.suspended";

    private final AccountAuthority authority;
    private final AccountSessions sessions;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    SuspendUser(AccountAuthority authority, AccountSessions sessions, CurrentUser currentUser, AuditTrail auditTrail) {
        this.authority = authority;
        this.sessions = sessions;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public void handle(UUID userId, String reason) {
        User target = authority.requireManageable(currentUser.require().id(), userId);
        if (!target.suspend()) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.ACCOUNT_STATUS_CONFLICT,
                    "Only an active account can be suspended (it is " + target.getStatus() + ").");
        }
        sessions.endAll(userId);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", userId.toString(), Map.of("reason", reason));
    }
}
