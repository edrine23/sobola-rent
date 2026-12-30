package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceRecord;
import com.sobolarent.legal.domain.ConsentType;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.persistence.LegalRecordStore;
import com.sobolarent.platform.security.CurrentUser;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The member's own legal position: what is accepted, what is pending, consents, full history. */
@Component
public class ViewMyLegalStatus {

    private final PublishedVersions versions;
    private final PendingAcceptances pending;
    private final LegalRecordStore records;
    private final CurrentUser currentUser;

    ViewMyLegalStatus(
            PublishedVersions versions, PendingAcceptances pending, LegalRecordStore records, CurrentUser currentUser) {
        this.versions = versions;
        this.pending = pending;
        this.records = records;
        this.currentUser = currentUser;
    }

    @Transactional(readOnly = true)
    public MyLegal handle() {
        UUID me = currentUser.require().id();
        return build(me, pending.requiredFor(me));
    }

    /** @param required what the member still has to accept; staff never have anything required */
    MyLegal build(UUID me, Set<LegalDocumentType> required) {
        boolean staff = currentUser.require().isStaff();
        List<AcceptanceRecord> history = records.acceptances(me);
        List<MyLegal.MyDocument> documents = Arrays.stream(LegalDocumentType.values())
                .map(type -> {
                    Optional<AcceptanceRecord> latest = history.stream()
                            .filter(acceptance -> acceptance.type() == type)
                            .findFirst();
                    return new MyLegal.MyDocument(
                            type,
                            latest.map(AcceptanceRecord::version).orElse(null),
                            latest.map(AcceptanceRecord::acceptedAt).orElse(null),
                            versions.inForce(type)
                                    .map(LegalDocument::getVersionNo)
                                    .orElse(null),
                            !staff && required.contains(type),
                            versions.upcoming(type).map(UpcomingVersion::of).orElse(null));
                })
                .toList();
        ConsentChoices consents = new ConsentChoices(
                records.currentConsent(me, ConsentType.MARKETING_EMAIL),
                records.currentConsent(me, ConsentType.MARKETING_SMS));
        return new MyLegal(documents, consents, history);
    }
}
