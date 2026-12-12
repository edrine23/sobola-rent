package com.sobolarent.platform.security;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import java.util.Objects;
import java.util.UUID;

/**
 * The "whom" half of staff authorization. A permission such as {@code user:suspend} lets you
 * suspend SOMEONE; this decides whom: only accounts strictly below your own level, and never your
 * own. Levels: a lower number is more power; 0 is the super admin; members have {@link
 * #NOT_STAFF}.
 *
 * <p>One exception, for staff management only: a super admin may change the roles of, or
 * deactivate, ANOTHER super admin. Without it a compromised or departed super admin could never be
 * removed. Every other action keeps the strict rule.
 *
 * <p>Use cases call this with levels read fresh from the database inside their transaction, not
 * from the cached snapshot, because a role change must apply at once for staff actions.
 */
public final class StaffHierarchy {

    public static final int SUPER_ADMIN_LEVEL = 0;

    /** The level of an account with no staff role: below every staff level. */
    public static final int NOT_STAFF = Integer.MAX_VALUE;

    private StaffHierarchy() {}

    /**
     * @throws ApiException.Forbidden {@code CANNOT_ACT_ON_OWN_ACCOUNT} or {@code
     *     TARGET_NOT_BELOW_YOUR_LEVEL}
     */
    public static void requireCanActOn(UUID actorId, int actorLevel, UUID targetId, int targetLevel) {
        check(actorId, actorLevel, targetId, targetLevel, false);
    }

    /** As {@link #requireCanActOn}, but a super admin may also manage another super admin. */
    public static void requireCanManageStaff(UUID actorId, int actorLevel, UUID targetId, int targetLevel) {
        check(actorId, actorLevel, targetId, targetLevel, true);
    }

    private static void check(UUID actorId, int actorLevel, UUID targetId, int targetLevel, boolean superAdminPeers) {
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(targetId, "targetId");
        if (actorId.equals(targetId)) {
            throw new ApiException.Forbidden(
                    CommonErrorCode.CANNOT_ACT_ON_OWN_ACCOUNT, "Staff actions apply to other accounts, not your own.");
        }
        boolean peerException = superAdminPeers && actorLevel == SUPER_ADMIN_LEVEL;
        if (actorLevel >= targetLevel && !peerException) {
            throw new ApiException.Forbidden(
                    CommonErrorCode.TARGET_NOT_BELOW_YOUR_LEVEL, "You can only act on accounts below your own level.");
        }
    }
}
