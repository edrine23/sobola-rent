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
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A verified identity turns out to be false (verification:revoke). The account loses its verified
 * status at once, the member is told, and the photos are kept as evidence for
 * {@code VERIFICATION_REVOKED_FILES_RETENTION_DAYS}. A new submission then goes through support.
 */
@Component
public class RevokeVerification {

    static final String AUDIT_REVOKED = "verification.revoked";

    private final IdentityVerificationRepository verifications;
    private final ReviewDetails details;
    private final IdentityApi identity;
    private final FilesApi files;
    private final VerificationMessages messages;
    private final Settings settings;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    RevokeVerification(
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

    /** @param reason for the audit log and staff; the member is not shown it */
    @Transactional
    public ReviewDetail handle(UUID id, String reason) {
        UUID staff = currentUser.require().id();
        IdentityVerification verification = details.load(id);
        ReviewDetails.requireNotOwn(verification, staff);
        Instant now = clock.now();
        String cleanReason = reason.trim();
        if (!verification.revoke(staff, now, cleanReason)) {
            throw new ApiException.Conflict(
                    VerificationErrorCode.VERIFICATION_STATUS_CONFLICT,
                    "Only a verified identity can be revoked (this one is " + verification.getStatus() + ").");
        }
        verifications.saveAndFlush(verification);
        identity.clearVerifiedIdentity(verification.getUserId());
        Instant until = now.plus(Duration.ofDays(settings.get(VerificationSettings.REVOKED_FILES_RETENTION_DAYS)));
        verification.fileIds().forEach(fileId -> files.retainUntil(fileId, until));
        auditTrail.record(
                currentUser.actor(),
                AUDIT_REVOKED,
                IdentityVerification.RECORD_TYPE,
                id.toString(),
                Map.of("userId", verification.getUserId().toString(), "reason", cleanReason));
        messages.revoked(identity.findAccount(verification.getUserId()).orElseThrow());
        return details.of(verification);
    }
}
