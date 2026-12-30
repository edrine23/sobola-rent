package com.sobolarent.verification.application;

import com.sobolarent.files.FilesApi;
import com.sobolarent.identity.IdentityApi;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.config.VerificationSettings;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import com.sobolarent.verification.domain.RejectionReason;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The officer holding the claim rejects, with a reason the member reads (and a note, required for
 * OTHER). The photos are deleted after {@code VERIFICATION_REJECTED_FILES_RETENTION_DAYS}. After a
 * DUPLICATE or SUSPECTED_FRAUD rejection the member must go through support.
 */
@Component
public class RejectVerification {

    static final String AUDIT_REJECTED = "verification.rejected";

    private final IdentityVerificationRepository verifications;
    private final ReviewDetails details;
    private final IdentityApi identity;
    private final FilesApi files;
    private final VerificationMessages messages;
    private final Settings settings;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    RejectVerification(
            IdentityVerificationRepository verifications,
            ReviewDetails details,
            IdentityApi identity,
            FilesApi files,
            VerificationMessages messages,
            Settings settings,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.verifications = verifications;
        this.details = details;
        this.identity = identity;
        this.files = files;
        this.messages = messages;
        this.settings = settings;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    /** @param note shown to the member; required when the reason is OTHER */
    @Transactional
    public ReviewDetail handle(UUID id, RejectionReason reason, String note) {
        String cleanNote = ApproveVerification.blankToNull(note);
        if (reason == RejectionReason.OTHER && cleanNote == null) {
            throw new ApiException.BusinessRuleViolation(
                    VerificationErrorCode.REJECTION_NOTE_REQUIRED, "Say what was wrong: the member reads this note.");
        }
        UUID officer = currentUser.require().id();
        IdentityVerification verification = details.requireHeld(id, officer);
        Instant now = clock.now();
        verification.reject(officer, now, reason, cleanNote);
        verifications.saveAndFlush(verification);
        Instant until = now.plus(Duration.ofDays(settings.get(VerificationSettings.REJECTED_FILES_RETENTION_DAYS)));
        verification.fileIds().forEach(fileId -> files.retainUntil(fileId, until));
        auditTrail.record(
                currentUser.actor(),
                AUDIT_REJECTED,
                IdentityVerification.RECORD_TYPE,
                id.toString(),
                Map.of("userId", verification.getUserId().toString(), "reason", reason.name()));
        messages.rejected(identity.findAccount(verification.getUserId()).orElseThrow(), reason, cleanNote);
        return details.of(verification);
    }
}
