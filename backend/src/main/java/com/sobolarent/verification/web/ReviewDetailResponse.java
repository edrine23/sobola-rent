package com.sobolarent.verification.web;

import com.sobolarent.verification.application.ReviewDetail;
import com.sobolarent.verification.domain.CheckResult;
import com.sobolarent.verification.domain.DocumentType;
import com.sobolarent.verification.domain.RejectionReason;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** One submission as staff see it. Photo links only for staff allowed to open identity documents. */
record ReviewDetailResponse(
        UUID id,

        @Schema(
                example = "IN_REVIEW",
                allowableValues = {"SUBMITTED", "IN_REVIEW", "VERIFIED", "REJECTED", "REVOKED"})
        String status,

        @Schema(example = "NATIONAL_ID") DocumentType documentType,
        @Schema(example = "CM**********CD") String ninMasked,
        @Schema(example = "******678") String cardNumberMasked,
        @Schema(example = "OKELLO") String surname,
        @Schema(example = "Jane Mary") String givenNames,
        @Schema(example = "1995-03-14") LocalDate dateOfBirth,
        @Schema(example = "31") int ageAtSubmission,
        @Schema(example = "2026-12-30T09:00:00Z") Instant submittedAt,

        @Schema(description = "What the automated check said; it never decides")
        CheckResponse check,

        @Schema(description = "The officer holding it; null when nobody does")
        UUID claimedBy,

        @Schema(example = "2026-12-30T09:30:00Z") Instant claimedUntil,
        UUID decidedBy,
        @Schema(example = "2026-12-30T09:12:00Z") Instant decidedAt,
        @Schema(example = "BLURRY_DOCUMENT") RejectionReason rejectionReason,

        @Schema(example = "Card clear, names match", description = "The member sees it after a rejection only")
        String decisionNote,

        UUID revokedBy,
        Instant revokedAt,

        @Schema(example = "Card reported stolen", description = "Staff only")
        String revokeReason,

        @Schema(description = "The account as it is now, to compare with the card")
        ApplicantResponse applicant,

        @Schema(description = "Every other account that submitted this NIN, newest first")
        List<SameNinResponse> sameNinElsewhere,

        @Schema(example = "1", description = "Submissions the same member made before this one")
        long earlierSubmissions,

        DocumentLinksResponse front,
        DocumentLinksResponse back,
        DocumentLinksResponse selfie) {

    record CheckResponse(
            @Schema(example = "NOT_CHECKED") CheckResult dataMatch,
            @Schema(example = "NOT_CHECKED") CheckResult faceMatch,

            @Schema(example = "STREAMLINE", description = "Null when no check was made")
            String provider,

            @Schema(example = "Card valid, NIN valid") String detail,
            @Schema(example = "2026-12-30T09:01:00Z") Instant checkedAt) {}

    record ApplicantResponse(
            UUID userId,
            @Schema(example = "SBL-7K3M-9QX2") String sobolaId,
            @Schema(example = "Jane") String firstName,
            @Schema(example = "Okello") String lastName,
            @Schema(example = "jane.okello@example.com") String email,
            @Schema(example = "+256772123456") String phone,

            @Schema(description = "False when suspended or deactivated")
            boolean active) {}

    record SameNinResponse(
            UUID verificationId,
            UUID userId,
            @Schema(example = "SBL-2B8C-4DXZ") String sobolaId,
            @Schema(example = "VERIFIED") String status,

            @Schema(description = "Verified on that account: reject this one as DUPLICATE")
            boolean verified,

            Instant submittedAt) {}

    static ReviewDetailResponse of(ReviewDetail d) {
        ReviewDetail.Applicant a = d.applicant();
        ReviewDetail.Check c = d.check();
        return new ReviewDetailResponse(
                d.id(),
                d.status(),
                d.documentType(),
                d.ninMasked(),
                d.cardNumberMasked(),
                d.surname(),
                d.givenNames(),
                d.dateOfBirth(),
                d.ageAtSubmission(),
                d.submittedAt(),
                new CheckResponse(c.dataMatch(), c.faceMatch(), c.provider(), c.detail(), c.checkedAt()),
                d.claimedBy(),
                d.claimedUntil(),
                d.decidedBy(),
                d.decidedAt(),
                d.rejectionReason(),
                d.decisionNote(),
                d.revokedBy(),
                d.revokedAt(),
                d.revokeReason(),
                new ApplicantResponse(
                        a.userId(), a.sobolaId(), a.firstName(), a.lastName(), a.email(), a.phone(), a.active()),
                d.sameNinElsewhere().stream()
                        .map(s -> new SameNinResponse(
                                s.verificationId(),
                                s.userId(),
                                s.sobolaId(),
                                s.status(),
                                s.verified(),
                                s.submittedAt()))
                        .toList(),
                d.earlierSubmissions(),
                DocumentLinksResponse.of(d.front()),
                DocumentLinksResponse.of(d.back()),
                DocumentLinksResponse.of(d.selfie()));
    }
}
