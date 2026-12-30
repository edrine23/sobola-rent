package com.sobolarent.verification;

import java.util.Optional;
import java.util.UUID;

/**
 * How other modules ask about a person's verified identity, for example a landlord enrolling a
 * tenant. Never exposes the NIN: a feature that needs it must not exist without a decision.
 *
 * <p>Call these inside the caller's own transaction: they join it.
 */
public interface VerificationApi {

    /** Staff approved this person's national ID and it was not revoked since. */
    boolean isVerified(UUID userId);

    /** The verified legal identity; empty when never verified, or revoked. */
    Optional<VerifiedIdentity> verifiedIdentity(UUID userId);
}
