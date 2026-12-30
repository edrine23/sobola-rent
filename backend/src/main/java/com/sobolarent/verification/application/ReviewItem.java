package com.sobolarent.verification.application;

import com.sobolarent.verification.domain.CheckResult;
import com.sobolarent.verification.domain.IdentityVerification;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of the review list: masked NIN, no photos, no audit.
 *
 * @param possibleDuplicate the NIN was already verified on another account at submission
 */
public record ReviewItem(
        UUID id,
        UUID userId,
        String status,
        String ninMasked,
        String surname,
        String givenNames,
        Instant submittedAt,
        boolean possibleDuplicate,
        CheckResult dataMatch,
        CheckResult faceMatch,
        UUID claimedBy,
        Instant claimedUntil) {

    static ReviewItem of(IdentityVerification v) {
        return new ReviewItem(
                v.getId(),
                v.getUserId(),
                v.getStatus().name(),
                v.getNinMasked(),
                v.getSurname(),
                v.getGivenNames(),
                v.getSubmittedAt(),
                v.getDuplicateOfUserId() != null,
                v.getDataMatch(),
                v.getFaceMatch(),
                v.getClaimedBy(),
                v.getClaimedUntil());
    }
}
