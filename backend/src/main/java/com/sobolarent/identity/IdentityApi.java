package com.sobolarent.identity;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may know about an account, and the few changes they may ask for. Identity
 * stays the only writer of accounts: modules call these instead of touching its tables.
 *
 * <p>Call these inside the caller's own transaction: they join it.
 */
public interface IdentityApi {

    /** The account, whatever its status; empty when there is none. */
    Optional<MemberAccount> findAccount(UUID userId);

    /**
     * Staff verified this person's national ID (verification module): the account's first and last
     * names become {@code givenNames} and {@code surname} as printed on the card, and the account is
     * marked identity-verified.
     *
     * @throws IllegalArgumentException when there is no such account
     */
    void recordVerifiedIdentity(UUID userId, String givenNames, String surname, Instant verifiedAt);

    /**
     * The verification was revoked: the account is no longer identity-verified. Its names stay.
     *
     * @throws IllegalArgumentException when there is no such account
     */
    void clearVerifiedIdentity(UUID userId);
}
