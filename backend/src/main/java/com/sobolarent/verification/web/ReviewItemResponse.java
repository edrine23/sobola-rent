package com.sobolarent.verification.web;

import com.sobolarent.verification.application.ReviewItem;
import com.sobolarent.verification.domain.CheckResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** One row of the review list: masked NIN, no photos. */
record ReviewItemResponse(
        UUID id,
        UUID userId,

        @Schema(
                example = "SUBMITTED",
                allowableValues = {"SUBMITTED", "IN_REVIEW", "VERIFIED", "REJECTED", "REVOKED"})
        String status,

        @Schema(example = "CM**********CD") String ninMasked,
        @Schema(example = "OKELLO") String surname,
        @Schema(example = "Jane Mary") String givenNames,
        @Schema(example = "2026-12-30T09:00:00Z") Instant submittedAt,

        @Schema(description = "The NIN was already verified on another account when this was submitted")
        boolean possibleDuplicate,

        @Schema(example = "NOT_CHECKED", description = "The automated check of the typed details")
        CheckResult dataMatch,

        @Schema(example = "NOT_CHECKED", description = "The automated check of the selfie")
        CheckResult faceMatch,

        @Schema(description = "The officer holding it; null when nobody does")
        UUID claimedBy,

        @Schema(example = "2026-12-30T09:30:00Z") Instant claimedUntil) {

    static ReviewItemResponse of(ReviewItem item) {
        return new ReviewItemResponse(
                item.id(),
                item.userId(),
                item.status(),
                item.ninMasked(),
                item.surname(),
                item.givenNames(),
                item.submittedAt(),
                item.possibleDuplicate(),
                item.dataMatch(),
                item.faceMatch(),
                item.claimedBy(),
                item.claimedUntil());
    }
}
