package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Role;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserStatus;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.security.CurrentUser;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replaces the roles of a staff account with the complete new set. Every role added or removed must
 * be below the admin's level; the super admin cap and "keep at least one super admin" apply. The
 * change takes effect on the account's next request.
 */
@Component
public class ChangeStaffRoles {

    public static final String AUDIT_ACTION = "staff.roles_changed";

    private final AccountAuthority authority;
    private final StaffRoles staffRoles;
    private final StaffInvitations invitations;
    private final AuthenticatedUserCache userCache;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    ChangeStaffRoles(
            AccountAuthority authority,
            StaffRoles staffRoles,
            StaffInvitations invitations,
            AuthenticatedUserCache userCache,
            CurrentUser currentUser,
            AuditTrail auditTrail) {
        this.authority = authority;
        this.staffRoles = staffRoles;
        this.invitations = invitations;
        this.userCache = userCache;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public AdminAccountView handle(UUID userId, Set<String> roleCodes, String reason) {
        UUID actorId = currentUser.require().id();
        User target = authority.requireManageableStaff(actorId, userId);
        if (target.getStatus() == UserStatus.DEACTIVATED) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.ACCOUNT_STATUS_CONFLICT, "A deactivated account's roles cannot be changed.");
        }
        Set<Role> next = staffRoles.resolve(roleCodes);
        Set<Role> current = new HashSet<>(target.getRoles());
        Set<Role> added = difference(next, current);
        Set<Role> removed = difference(current, next);
        if (added.isEmpty() && removed.isEmpty()) {
            return AdminAccountView.of(target, invitations.isPending(target));
        }
        Set<Role> changed = new HashSet<>(added);
        changed.addAll(removed);
        staffRoles.requireGrantable(authority.levelOf(actorId), changed);
        if (contains(added, Role.SUPER_ADMIN)) {
            staffRoles.requireRoomForAnotherSuperAdmin();
        }
        if (contains(removed, Role.SUPER_ADMIN)) {
            staffRoles.requireAnotherSuperAdminRemains();
        }

        Set<String> before = new TreeSet<>(target.roleCodes());
        target.replaceRoles(next);
        userCache.evictAfterCommit(userId);
        auditTrail.record(
                currentUser.actor(),
                AUDIT_ACTION,
                "USER",
                userId.toString(),
                Map.of("from", before, "to", new TreeSet<>(target.roleCodes()), "reason", reason));
        return AdminAccountView.of(target, invitations.isPending(target));
    }

    private static Set<Role> difference(Set<Role> from, Set<Role> minus) {
        Set<Role> result = new HashSet<>(from);
        result.removeAll(minus);
        return result;
    }

    private static boolean contains(Set<Role> roles, String code) {
        return roles.stream().anyMatch(role -> code.equals(role.getCode()));
    }
}
