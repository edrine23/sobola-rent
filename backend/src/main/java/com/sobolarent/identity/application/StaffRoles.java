package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.Role;
import com.sobolarent.identity.domain.RoleRepository;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.StaffHierarchy;
import com.sobolarent.platform.support.AdvisoryLocks;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The rules for which staff roles may be given or taken, and the super admin cap. */
@Component
class StaffRoles {

    static final String SUPER_ADMIN_CAP_LOCK = "identity.super-admin-cap";

    private final RoleRepository roles;
    private final UserRepository users;
    private final AdvisoryLocks locks;

    StaffRoles(RoleRepository roles, UserRepository users, AdvisoryLocks locks) {
        this.roles = roles;
        this.users = users;
        this.locks = locks;
    }

    /** The roles named, all of them staff roles. */
    Set<Role> resolve(Set<String> codes) {
        Set<String> trimmed = codes.stream().map(String::trim).collect(Collectors.toSet());
        List<Role> found = roles.findAllById(trimmed);
        if (found.size() != trimmed.size()) {
            Set<String> unknown = new TreeSet<>(trimmed);
            found.forEach(role -> unknown.remove(role.getCode()));
            throw new ApiException.BusinessRuleViolation(IdentityErrorCode.ROLE_UNKNOWN, "Unknown role(s): " + unknown);
        }
        for (Role role : found) {
            if (!role.isStaff()) {
                throw new ApiException.BusinessRuleViolation(
                        IdentityErrorCode.ROLE_NOT_STAFF,
                        role.getCode() + " is not a staff role. Staff accounts hold staff roles only.");
            }
        }
        return new HashSet<>(found);
    }

    /** Only roles below your own level, except that a super admin may make another super admin. */
    void requireGrantable(int actorLevel, Set<Role> changed) {
        for (Role role : changed) {
            boolean superAdminBySuperAdmin =
                    Role.SUPER_ADMIN.equals(role.getCode()) && actorLevel == StaffHierarchy.SUPER_ADMIN_LEVEL;
            if (role.getHierarchyLevel() <= actorLevel && !superAdminBySuperAdmin) {
                throw new ApiException.Forbidden(
                        IdentityErrorCode.ROLE_NOT_BELOW_YOUR_LEVEL,
                        "You can only grant or remove roles below your own level (" + role.getCode() + ").");
            }
        }
    }

    /**
     * Under an advisory lock held until commit, so two simultaneous promotions cannot both take the
     * last place. Deactivated accounts do not count.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void requireRoomForAnotherSuperAdmin() {
        locks.lock(SUPER_ADMIN_CAP_LOCK);
        if (users.countLiveHolders(Role.SUPER_ADMIN) >= Role.MAX_SUPER_ADMINS) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.SUPER_ADMIN_LIMIT_REACHED,
                    "There are already " + Role.MAX_SUPER_ADMINS + " super admins.");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void requireAnotherSuperAdminRemains() {
        locks.lock(SUPER_ADMIN_CAP_LOCK);
        if (users.countLiveHolders(Role.SUPER_ADMIN) <= 1) {
            throw new ApiException.Conflict(
                    IdentityErrorCode.LAST_SUPER_ADMIN, "The platform must keep at least one super admin.");
        }
    }
}
