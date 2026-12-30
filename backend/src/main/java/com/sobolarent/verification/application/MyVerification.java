package com.sobolarent.verification.application;

import com.sobolarent.files.FileLinks;
import com.sobolarent.files.FilesApi;
import com.sobolarent.verification.domain.DocumentType;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.RejectionReason;
import com.sobolarent.verification.domain.VerificationStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The member's own view: their latest submission, or status NOT_STARTED.
 *
 * @param canSubmit whether a new submission would be accepted now (the 30-day limit aside)
 * @param note what the officer wrote for the member, after a rejection only
 */
public record MyVerification(
        String status,
        UUID id,
        DocumentType documentType,
        String ninMasked,
        String cardNumberMasked,
        String surname,
        String givenNames,
        LocalDate dateOfBirth,
        Instant submittedAt,
        Instant decidedAt,
        RejectionReason rejectionReason,
        String note,
        boolean canSubmit,
        FileLinks front,
        FileLinks back,
        FileLinks selfie) {

    static final String NOT_STARTED = "NOT_STARTED";

    static MyVerification notStarted() {
        return new MyVerification(
                NOT_STARTED, null, null, null, null, null, null, null, null, null, null, null, true, null, null, null);
    }

    /** Call inside a transaction: the photo links come from the files module. */
    static MyVerification of(IdentityVerification v, boolean canSubmit, FilesApi files) {
        // The reviewer's note is for the member only after a rejection; an approval note stays internal.
        String note = v.getStatus() == VerificationStatus.REJECTED ? v.getDecisionNote() : null;
        return new MyVerification(
                v.getStatus().name(),
                v.getId(),
                v.getDocumentType(),
                v.getNinMasked(),
                v.getCardNumberMasked(),
                v.getSurname(),
                v.getGivenNames(),
                v.getDateOfBirth(),
                v.getSubmittedAt(),
                v.getDecidedAt(),
                v.getRejectionReason(),
                note,
                canSubmit,
                files.linksForCurrentUser(v.getFrontFileId()).orElse(null),
                files.linksForCurrentUser(v.getBackFileId()).orElse(null),
                files.linksForCurrentUser(v.getSelfieFileId()).orElse(null));
    }

    /** Open or verified: nothing to submit; rejected: unless blocked; revoked: support only. */
    static boolean canSubmitAfter(IdentityVerification latest) {
        return !latest.getStatus().isOpen()
                && latest.getStatus() != VerificationStatus.VERIFIED
                && latest.allowsResubmission();
    }
}
