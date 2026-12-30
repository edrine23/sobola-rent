package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalApi;
import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceSource;
import com.sobolarent.legal.domain.ConsentType;
import com.sobolarent.legal.persistence.LegalRecordStore;
import com.sobolarent.platform.error.ApiException;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The {@link LegalApi} other modules call. Every method joins the caller's transaction. */
@Component
class LegalApiImpl implements LegalApi {

    private final Acceptances acceptances;
    private final LegalRecordStore records;

    LegalApiImpl(Acceptances acceptances, LegalRecordStore records) {
        this.acceptances = acceptances;
        this.records = records;
    }

    @Override
    @Transactional
    public void record(UUID userId, LegalDocumentType type, int version) {
        acceptances.accept(userId, type, version, AcceptanceSource.APPLICATION);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAccepted(UUID userId, LegalDocumentType type) {
        return acceptances.hasAccepted(userId, type);
    }

    @Override
    @Transactional(readOnly = true)
    public void requireAccepted(UUID userId, LegalDocumentType type) {
        if (!acceptances.hasAccepted(userId, type)) {
            throw new ApiException.Forbidden(
                    LegalErrorCode.LEGAL_ACCEPTANCE_REQUIRED,
                    "Accept the current " + PublishedVersions.name(type) + " first.");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean mayEmail(UUID userId) {
        return records.currentConsent(userId, ConsentType.MARKETING_EMAIL);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean maySms(UUID userId) {
        return records.currentConsent(userId, ConsentType.MARKETING_SMS);
    }
}
