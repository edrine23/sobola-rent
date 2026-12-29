/**
 * Accounts, sign-in and sessions: sign-up as a member, sign-in with email or phone, rotating
 * refresh tokens, the signed-in user's profile, password change and the first super admin; one-time
 * codes for verifying email and phone, password recovery and contact changes. Plugs into the
 * platform's security through {@code AuthenticatedUserLoader}, and sends its messages through
 * {@code NotificationsApi}.
 *
 * <p>See {@code docs/features/identity.md}.
 */
@ApplicationModule(
        displayName = "Identity",
        allowedDependencies = {"notifications", "files"})
package com.sobolarent.identity;

import org.springframework.modulith.ApplicationModule;
