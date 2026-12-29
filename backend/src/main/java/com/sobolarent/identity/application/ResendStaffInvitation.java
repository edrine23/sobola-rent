package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserStatus;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** A fresh invitation link for a staff account that has not accepted yet; the old link stops working. */
@Component
public class ResendStaffInvitation {

    public static final String AUDIT_ACTION = "staff.invitation_resent";

    private final AccountAuthority authority;
    private final StaffInvitations invitations;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    ResendStaffInvitation(
            AccountAuthority authority, StaffInvitations invitations, CurrentUser currentUser, AuditTrail auditTrail) {
        this.authority = authority;
        this.invitations = invitations;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public void handle(UUID userId) {
        UUID actorId = currentUser.require().id();
        User target = authority.requireManageableStaff(actorId, userId);
        if (target.getStatus() != UserStatus.INVITED) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.ACCOUNT_STATUS_CONFLICT,
                    "Only an account that has not accepted its invitation can be invited again (it is "
                            + target.getStatus() + ").");
        }
        invitations.send(target, actorId);
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", userId.toString(), Map.of());
    }
}
