package com.sobolarent.verification.application;

import com.sobolarent.files.FilesApi;
import com.sobolarent.identity.IdentityApi;
import com.sobolarent.identity.MemberAccount;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import com.sobolarent.verification.domain.VerificationStatus;
import java.time.Period;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds what staff see of one submission and audits the look ({@code verification.viewed}): it is
 * personal data. Photo links come from the files module, which decides who may open them and audits
 * staff views of identity documents itself.
 */
@Component
class ReviewDetails {

    static final String AUDIT_VIEWED = "verification.viewed";

    private final IdentityVerificationRepository verifications;
    private final IdentityApi identity;
    private final FilesApi files;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    ReviewDetails(
            IdentityVerificationRepository verifications,
            IdentityApi identity,
            FilesApi files,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.verifications = verifications;
        this.identity = identity;
        this.files = files;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    static ApiException.NotFound notFound() {
        return new ApiException.NotFound(
                VerificationErrorCode.VERIFICATION_NOT_FOUND, "No such identity verification.");
    }

    IdentityVerification load(UUID id) {
        return verifications.findById(id).orElseThrow(ReviewDetails::notFound);
    }

    /** Staff never review their own submission (a member who later became staff included). */
    static void requireNotOwn(IdentityVerification verification, UUID staffId) {
        if (verification.getUserId().equals(staffId)) {
            throw new ApiException.Forbidden(
                    VerificationErrorCode.CANNOT_REVIEW_OWN_VERIFICATION,
                    "You cannot review your own identity verification.");
        }
    }

    /** The row, which this officer may decide: not their own, open, and claimed by them right now. */
    IdentityVerification requireHeld(UUID id, UUID officer) {
        IdentityVerification verification = load(id);
        requireNotOwn(verification, officer);
        if (!verification.getStatus().isOpen()) {
            throw new ApiException.Conflict(
                    VerificationErrorCode.VERIFICATION_STATUS_CONFLICT,
                    "This submission was already decided (" + verification.getStatus() + ").");
        }
        if (!verification.isClaimedBy(officer, clock.now())) {
            throw new ApiException.Conflict(
                    VerificationErrorCode.VERIFICATION_CLAIM_REQUIRED,
                    "Claim this submission before deciding it (or claim it again: your claim ran out).");
        }
        return verification;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    ReviewDetail of(IdentityVerification v) {
        auditTrail.record(
                currentUser.actor(),
                AUDIT_VIEWED,
                IdentityVerification.RECORD_TYPE,
                v.getId().toString(),
                Map.of("status", v.getStatus().name()));
        MemberAccount account = identity.findAccount(v.getUserId()).orElseThrow();
        List<ReviewDetail.SameNin> sameNin = verifications.findSameNinElsewhere(v.getNinHash(), v.getUserId()).stream()
                .map(other -> new ReviewDetail.SameNin(
                        other.getId(),
                        other.getUserId(),
                        identity.findAccount(other.getUserId())
                                .map(MemberAccount::sobolaId)
                                .orElse(null),
                        other.getStatus().name(),
                        other.getStatus() == VerificationStatus.VERIFIED,
                        other.getSubmittedAt()))
                .toList();
        long earlier = verifications.countByUserIdAndSubmittedAtBefore(v.getUserId(), v.getSubmittedAt());
        return new ReviewDetail(
                v.getId(),
                v.getStatus().name(),
                v.getDocumentType(),
                v.getNinMasked(),
                v.getCardNumberMasked(),
                v.getSurname(),
                v.getGivenNames(),
                v.getDateOfBirth(),
                Period.between(v.getDateOfBirth(), clock.toBusinessDate(v.getSubmittedAt()))
                        .getYears(),
                v.getSubmittedAt(),
                new ReviewDetail.Check(
                        v.getDataMatch(), v.getFaceMatch(), v.getCheckProvider(), v.getCheckDetail(), v.getCheckedAt()),
                v.getClaimedBy(),
                v.getClaimedUntil(),
                v.getDecidedBy(),
                v.getDecidedAt(),
                v.getRejectionReason(),
                v.getDecisionNote(),
                v.getRevokedBy(),
                v.getRevokedAt(),
                v.getRevokeReason(),
                new ReviewDetail.Applicant(
                        account.id(),
                        account.sobolaId(),
                        account.firstName(),
                        account.lastName(),
                        account.email(),
                        account.phone(),
                        account.active()),
                sameNin,
                earlier,
                files.linksForCurrentUser(v.getFrontFileId()).orElse(null),
                files.linksForCurrentUser(v.getBackFileId()).orElse(null),
                files.linksForCurrentUser(v.getSelfieFileId()).orElse(null));
    }
}
