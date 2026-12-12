package com.sobolarent.platform.security;

import java.util.Optional;
import java.util.UUID;

/**
 * Builds the {@link AuthenticatedUser} snapshot from the database. Implemented by the identity
 * module in M3: the platform never imports a feature module, so the module implements an interface
 * the platform owns. Until an implementation exists, no token authenticates anyone.
 */
public interface AuthenticatedUserLoader {

    /** Empty when the user does not exist, or no longer exists. */
    Optional<AuthenticatedUser> load(UUID userId);
}
