package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Role;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserStatus;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Closes a staff account for good: every session ends, an open invitation dies, the row and its
 * roles stay for history and the email stays taken.
 */
@Component
public class DeactivateStaff {

    public static final String AUDIT_ACTION = "staff.deactivated";

    private final AccountAuthority authority;
    private final StaffRoles staffRoles;
    private final StaffInvitations invitations;
    private final AccountSessions sessions;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    DeactivateStaff(
            AccountAuthority authority,
            StaffRoles staffRoles,
            StaffInvitations invitations,
            AccountSessions sessions,
            CurrentUser currentUser,
            AuditTrail auditTrail) {
        this.authority = authority;
        this.staffRoles = staffRoles;
        this.invitations = invitations;
        this.sessions = sessions;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public void handle(UUID userId, String reason) {
        User target = authority.requireManageableStaff(currentUser.require().id(), userId);
        if (target.getStatus() == UserStatus.DEACTIVATED) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.ACCOUNT_STATUS_CONFLICT, "This account is already deactivated.");
        }
        if (target.hasRole(Role.SUPER_ADMIN)) {
            staffRoles.requireAnotherSuperAdminRemains();
        }
        target.deactivate();
        invitations.revoke(userId);
        sessions.endAll(userId);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", userId.toString(), Map.of("reason", reason));
    }
}
