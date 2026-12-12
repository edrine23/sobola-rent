package com.sobolarent.identity.domain;

/** An account's lifecycle. A temporary sign-in lockout is not a status: it expires on its own. */
public enum UserStatus {
    /** A staff account created by an admin, waiting for its invitation to be accepted (M5). */
    INVITED,
    /** May use the platform. */
    ACTIVE,
    /** Blocked by staff (fraud, abuse). Reversible by staff. */
    SUSPENDED,
    /** Closed for good. The row is kept for history (leases, payments, audit). */
    DEACTIVATED;

    public boolean canSignIn() {
        return this == ACTIVE;
    }
}
