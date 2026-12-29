package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.StaffHierarchy;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * May this staff member act on that account? The permission is checked on the endpoint; this adds
 * the hierarchy: never on your own account, only on accounts below your level. Levels are read
 * fresh from the database, not from the 60-second user cache, so a role just removed stops counting
 * at once.
 */
@Component
class AccountAuthority {

    private final UserRepository users;

    AccountAuthority(UserRepository users) {
        this.users = users;
    }

    /** Any account below the actor (members are below every staff role). */
    User requireManageable(UUID actorId, UUID targetId) {
        User target = find(targetId);
        StaffHierarchy.requireCanActOn(actorId, levelOf(actorId), target.getId(), target.staffLevel());
        return target;
    }

    /**
     * A staff account below the actor. A super admin may also act on another super admin (making,
     * changing or closing one), never on themselves.
     */
    User requireManageableStaff(UUID actorId, UUID targetId) {
        User target = find(targetId);
        StaffHierarchy.requireCanManageStaff(actorId, levelOf(actorId), target.getId(), target.staffLevel());
        if (!target.isStaff()) {
            throw new ApiException.BusinessRuleViolation(
                    IdentityErrorCode.NOT_A_STAFF_ACCOUNT, "This action applies to staff accounts only.");
        }
        return target;
    }

    int levelOf(UUID actorId) {
        return users.findWithRolesById(actorId).map(User::staffLevel).orElse(StaffHierarchy.NOT_STAFF);
    }

    private User find(UUID targetId) {
        return users.findWithRolesById(targetId).orElseThrow(AccountAuthority::notFound);
    }

    static ApiException notFound() {
        return new ApiException.NotFound(IdentityErrorCode.USER_NOT_FOUND, "No account matches.");
    }
}
