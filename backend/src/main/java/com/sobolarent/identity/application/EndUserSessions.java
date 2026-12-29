package com.sobolarent.identity.application;

import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Signs an account out everywhere (a lost phone, a shared password); the account stays active. */
@Component
public class EndUserSessions {

    public static final String AUDIT_ACTION = "user.sessions_ended";

    private final AccountAuthority authority;
    private final AccountSessions sessions;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    EndUserSessions(
            AccountAuthority authority, AccountSessions sessions, CurrentUser currentUser, AuditTrail auditTrail) {
        this.authority = authority;
        this.sessions = sessions;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public void handle(UUID userId, String reason) {
        authority.requireManageable(currentUser.require().id(), userId);
        sessions.endAll(userId);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", userId.toString(), Map.of("reason", reason));
    }
}
