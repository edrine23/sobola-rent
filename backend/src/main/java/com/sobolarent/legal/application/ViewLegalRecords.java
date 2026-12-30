package com.sobolarent.legal.application;

import com.sobolarent.identity.IdentityApi;
import com.sobolarent.legal.persistence.LegalRecordStore;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff (user:read): one person's acceptances and consents, for a dispute or a data request.
 * Audited. Members are below every staff role; staff accounts accept nothing, so theirs is empty.
 */
@Component
public class ViewLegalRecords {

    public static final String AUDIT_ACTION = "legal.records_viewed";

    private final IdentityApi identity;
    private final LegalRecordStore records;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    ViewLegalRecords(IdentityApi identity, LegalRecordStore records, CurrentUser currentUser, AuditTrail auditTrail) {
        this.identity = identity;
        this.records = records;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public UserLegalRecords handle(UUID userId) {
        if (identity.findAccount(userId).isEmpty()) {
            throw new ApiException.NotFound(LegalErrorCode.USER_NOT_FOUND, "No such account.");
        }
        auditTrail.record(currentUser.actor(), AUDIT_ACTION, "USER", userId.toString(), Map.of());
        return new UserLegalRecords(records.acceptances(userId), records.consents(userId));
    }
}
