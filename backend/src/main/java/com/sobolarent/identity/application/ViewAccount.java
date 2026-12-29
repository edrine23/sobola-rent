package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** One account as staff see it, by id. The hierarchy applies and every look is audited. */
@Component
public class ViewAccount {

    public static final String AUDIT_ACTION = "user.viewed";

    private final AccountAuthority authority;
    private final StaffInvitations invitations;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    ViewAccount(
            AccountAuthority authority, StaffInvitations invitations, CurrentUser currentUser, AuditTrail auditTrail) {
        this.authority = authority;
        this.invitations = invitations;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public AdminAccountView handle(UUID userId) {
        User user = authority.requireManageable(currentUser.require().id(), userId);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", userId.toString(), Map.of("via", "id"));
        return AdminAccountView.of(user, invitations.isPending(user));
    }
}
