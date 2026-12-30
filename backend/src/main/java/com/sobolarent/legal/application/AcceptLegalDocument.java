package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceSource;
import com.sobolarent.platform.security.CurrentUser;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The member accepts a version when asked: one in force, or one announced (early is fine), never an
 * older one. Safe to repeat.
 */
@Component
public class AcceptLegalDocument {

    private final Acceptances acceptances;
    private final PendingAcceptances pending;
    private final ViewMyLegalStatus status;
    private final CurrentUser currentUser;

    AcceptLegalDocument(
            Acceptances acceptances, PendingAcceptances pending, ViewMyLegalStatus status, CurrentUser currentUser) {
        this.acceptances = acceptances;
        this.pending = pending;
        this.status = status;
        this.currentUser = currentUser;
    }

    @Transactional
    public MyLegal handle(LegalDocumentType type, int version) {
        UUID me = currentUser.require().id();
        acceptances.accept(me, type, version, AcceptanceSource.PROMPT);
        // The cached answer is cleared only after commit: work out what is required afresh for the reply.
        return status.build(me, pending.compute(me));
    }
}
