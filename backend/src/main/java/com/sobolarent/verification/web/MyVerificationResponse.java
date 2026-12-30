package com.sobolarent.verification.web;

import com.sobolarent.verification.application.MyVerification;
import com.sobolarent.verification.domain.DocumentType;
import com.sobolarent.verification.domain.RejectionReason;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** My latest identity verification, or status NOT_STARTED with everything else empty. */
record MyVerificationResponse(
        @Schema(
                example = "SUBMITTED",
                allowableValues = {"NOT_STARTED", "SUBMITTED", "IN_REVIEW", "VERIFIED", "REJECTED", "REVOKED"})
        String status,

        UUID id,
        @Schema(example = "NATIONAL_ID") DocumentType documentType,
        @Schema(example = "CM**********CD") String ninMasked,
        @Schema(example = "******678") String cardNumberMasked,
        @Schema(example = "OKELLO") String surname,
        @Schema(example = "Jane Mary") String givenNames,
        @Schema(example = "1995-03-14") LocalDate dateOfBirth,
        @Schema(example = "2026-12-30T09:00:00Z") Instant submittedAt,
        @Schema(example = "2026-12-30T11:30:00Z") Instant decidedAt,

        @Schema(example = "NAME_MISMATCH", description = "After a rejection")
        RejectionReason rejectionReason,

        @Schema(
                example = "Use the names exactly as on the card",
                description = "The reviewer's note, after a rejection")
        String note,

        @Schema(description = "Whether a new submission would be accepted now (offer \"submit again\" only then)")
        boolean canSubmit,

        DocumentLinksResponse front,
        DocumentLinksResponse back,
        DocumentLinksResponse selfie) {

    static MyVerificationResponse of(MyVerification view) {
        return new MyVerificationResponse(
                view.status(),
                view.id(),
                view.documentType(),
                view.ninMasked(),
                view.cardNumberMasked(),
                view.surname(),
                view.givenNames(),
                view.dateOfBirth(),
                view.submittedAt(),
                view.decidedAt(),
                view.rejectionReason(),
                view.note(),
                view.canSubmit(),
                DocumentLinksResponse.of(view.front()),
                DocumentLinksResponse.of(view.back()),
                DocumentLinksResponse.of(view.selfie()));
    }
}
