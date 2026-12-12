/**
 * Accounts, sign-in and sessions: sign-up as a member, sign-in with email or phone, rotating
 * refresh tokens, the signed-in user's profile, password change and the first super admin. Plugs
 * into the platform's security through {@code AuthenticatedUserLoader}.
 *
 * <p>See {@code docs/features/identity.md}.
 */
@ApplicationModule(displayName = "Identity")
package com.sobolarent.identity;

import org.springframework.modulith.ApplicationModule;
