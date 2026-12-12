package com.sobolarent.platform.security;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A read-only snapshot of the signed-in user, built by the identity module and cached briefly.
 * Never a JPA entity: an entity shared between requests through a cache is shared mutable state.
 *
 * @param active false for any state that must not use the API (suspended, deactivated, ...). The
 *     identity module maps its own statuses to this.
 * @param roles role codes, for display and auditing only. Authorization checks use {@code
 *     permissions}, never roles.
 * @param staffLevel the most powerful (lowest) hierarchy level among the user's staff roles, or
 *     {@link StaffHierarchy#NOT_STAFF} for members. 0 is the super admin.
 * @param mustChangePassword a temporary password is in use: only the exempt endpoints work
 *     ({@link PasswordChangeGate})
 * @param tokensValidAfter tokens issued before this instant are refused ("log out everywhere",
 *     password change). Null means no cut-off.
 */
public record AuthenticatedUser(
        UUID id,
        boolean active,
        Set<String> roles,
        Set<String> permissions,
        int staffLevel,
        boolean mustChangePassword,
        Instant tokensValidAfter) {

    public AuthenticatedUser {
        Objects.requireNonNull(id, "id");
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }

    public boolean isStaff() {
        return staffLevel != StaffHierarchy.NOT_STAFF;
    }

    /**
     * JWT "issued at" has one-second precision, so the cut-off is compared at second precision too.
     * A token issued in the same second as the cut-off is still accepted: the new token issued right
     * after a password change must not be refused.
     */
    public boolean acceptsTokenIssuedAt(Instant issuedAt) {
        return tokensValidAfter == null
                || (issuedAt != null && !issuedAt.isBefore(tokensValidAfter.truncatedTo(ChronoUnit.SECONDS)));
    }
}
