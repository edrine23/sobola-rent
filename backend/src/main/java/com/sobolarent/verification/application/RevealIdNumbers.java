package com.sobolarent.verification.application;

import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.verification.domain.IdentityVerification;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The full NIN and card number of one submission, for staff holding nin:read-full, with a reason.
 * Every reveal is audited (who, whose, why); the numbers themselves never go into the audit log.
 */
@Component
public class RevealIdNumbers {

    static final String AUDIT_REVEALED = "verification.nin_revealed";

    private final ReviewDetails details;
    private final NinProtector ninProtector;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    RevealIdNumbers(ReviewDetails details, NinProtector ninProtector, CurrentUser currentUser, AuditTrail auditTrail) {
        this.details = details;
        this.ninProtector = ninProtector;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public RevealedIdNumbers handle(UUID id, String reason) {
        IdentityVerification verification = details.load(id);
        ReviewDetails.requireNotOwn(verification, currentUser.require().id());
        auditTrail.record(
                currentUser.actor(),
                AUDIT_REVEALED,
                IdentityVerification.RECORD_TYPE,
                id.toString(),
                Map.of("userId", verification.getUserId().toString(), "reason", reason.trim()));
        return new RevealedIdNumbers(ninProtector.openNin(verification), ninProtector.openCardNumber(verification));
    }
}
