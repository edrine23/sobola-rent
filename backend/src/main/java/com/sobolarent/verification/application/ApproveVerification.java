package com.sobolarent.verification.application;

import com.sobolarent.identity.IdentityApi;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The officer holding the claim approves. In one transaction: the row becomes VERIFIED (the unique
 * index on verified NINs settles a race between two approvals of the same NIN), identity adopts the
 * names on the card and marks the account verified, and the member is told. The photos of a verified
 * identity are kept.
 */
@Component
public class ApproveVerification {

    static final String AUDIT_APPROVED = "verification.approved";

    private final IdentityVerificationRepository verifications;
    private final ReviewDetails details;
    private final IdentityApi identity;
    private final VerificationMessages messages;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    ApproveVerification(
            IdentityVerificationRepository verifications,
            ReviewDetails details,
            IdentityApi identity,
            VerificationMessages messages,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.verifications = verifications;
        this.details = details;
        this.identity = identity;
        this.messages = messages;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    /** @param note optional, kept with the decision for staff (the member does not see it) */
    @Transactional
    public ReviewDetail handle(UUID id, String note) {
        UUID officer = currentUser.require().id();
        IdentityVerification verification = details.requireHeld(id, officer);
        verifications
                .findVerifiedOwner(verification.getNinHash())
                .filter(owner -> !owner.equals(verification.getUserId()))
                .ifPresent(owner -> {
                    throw new ApiException.Conflict(
                            VerificationErrorCode.NIN_ALREADY_VERIFIED,
                            "This NIN is already verified on another account. Reject it as DUPLICATE.");
                });
        Instant now = clock.now();
        verification.approve(officer, now, blankToNull(note));
        verifications.saveAndFlush(verification); // the verified-NIN unique index answers now, as a 409
        identity.recordVerifiedIdentity(
                verification.getUserId(), verification.getGivenNames(), verification.getSurname(), now);
        auditTrail.record(
                currentUser.actor(),
                AUDIT_APPROVED,
                IdentityVerification.RECORD_TYPE,
                id.toString(),
                Map.of("userId", verification.getUserId().toString()));
        messages.approved(identity.findAccount(verification.getUserId()).orElseThrow());
        return details.of(verification);
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
