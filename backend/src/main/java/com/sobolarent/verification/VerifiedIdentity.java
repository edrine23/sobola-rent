package com.sobolarent.verification;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A person's identity as verified by staff from their national ID ({@link VerificationApi}).
 *
 * @param surname and {@code givenNames}: as printed on the card
 * @param verifiedAt when staff approved it
 */
public record VerifiedIdentity(
        UUID userId, String surname, String givenNames, LocalDate dateOfBirth, Instant verifiedAt) {}
