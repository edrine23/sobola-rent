/**
 * Identity verification: a member proves who they are with their national ID (the NIN, the card
 * number, the names and date of birth as printed, photos of both sides and a selfie holding it) and
 * staff review it. Approval makes the account's names the ones on the card.
 *
 * <p>The NIN and card number are sealed, with an HMAC blind index on the NIN so a NIN verified on
 * one account cannot be approved on another. An automated check against the authority can be
 * plugged in behind {@code IdentityChecker}; it runs in a background job and only helps the
 * officer, who always decides (ADR 0004).
 *
 * <p>Other modules ask about someone's verified identity through
 * {@link com.sobolarent.verification.VerificationApi}.
 *
 * <p>See {@code docs/features/verification.md}.
 */
@ApplicationModule(
        displayName = "Verification",
        allowedDependencies = {"identity", "files", "notifications"})
package com.sobolarent.verification;

import org.springframework.modulith.ApplicationModule;
