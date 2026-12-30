package com.sobolarent.verification.application;

import com.sobolarent.files.FileLinks;
import com.sobolarent.verification.domain.CheckResult;
import com.sobolarent.verification.domain.DocumentType;
import com.sobolarent.verification.domain.RejectionReason;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One submission as staff see it (opening it is audited). Photo links are present only for staff
 * allowed to open identity documents, or for the officer holding the claim.
 *
 * @param applicant the account as it is now, to compare with the card
 * @param check what the automated check said, if one is configured
 * @param sameNinElsewhere every other account that submitted this NIN, newest first
 * @param earlierSubmissions how many submissions the same member made before this one
 */
public record ReviewDetail(
        UUID id,
        String status,
        DocumentType documentType,
        String ninMasked,
        String cardNumberMasked,
        String surname,
        String givenNames,
        LocalDate dateOfBirth,
        int ageAtSubmission,
        Instant submittedAt,
        Check check,
        UUID claimedBy,
        Instant claimedUntil,
        UUID decidedBy,
        Instant decidedAt,
        RejectionReason rejectionReason,
        String decisionNote,
        UUID revokedBy,
        Instant revokedAt,
        String revokeReason,
        Applicant applicant,
        List<SameNin> sameNinElsewhere,
        long earlierSubmissions,
        FileLinks front,
        FileLinks back,
        FileLinks selfie) {

    /** The account behind the submission. */
    public record Applicant(
            UUID userId,
            String sobolaId,
            String firstName,
            String lastName,
            String email,
            String phone,
            boolean active) {}

    /** @param verified this NIN is VERIFIED on that account: reject as DUPLICATE */
    public record SameNin(
            UUID verificationId, UUID userId, String sobolaId, String status, boolean verified, Instant submittedAt) {}

    /**
     * @param provider null when no check was made
     * @param checkedAt when both answers were final; null while pending or never checked
     */
    public record Check(
            CheckResult dataMatch, CheckResult faceMatch, String provider, String detail, Instant checkedAt) {}
}
