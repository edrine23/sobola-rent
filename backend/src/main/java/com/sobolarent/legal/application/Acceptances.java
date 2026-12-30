package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceSource;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.persistence.LegalRecordStore;
import com.sobolarent.platform.audit.RequestMetadata;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Recording and checking acceptances. "Accepted" means: accepted the newest material version in
 * force, or a newer one, so a minor change never asks anyone again. Each acceptance stores the exact
 * text's hash and where the request came from. Callers provide the transaction.
 */
@Component
class Acceptances {

    private final PublishedVersions versions;
    private final LegalRecordStore records;
    private final PendingAcceptances pending;
    private final BusinessClock clock;

    Acceptances(PublishedVersions versions, LegalRecordStore records, PendingAcceptances pending, BusinessClock clock) {
        this.versions = versions;
        this.records = records;
        this.pending = pending;
        this.clock = clock;
    }

    /** Sign-up accepts exactly what is in force: what the person was just shown. */
    void acceptCurrent(UUID userId, LegalDocumentType type, int version, AcceptanceSource source) {
        LegalDocument current = versions.inForce(type)
                .orElseThrow(() -> new ApiException.ServiceUnavailable(
                        LegalErrorCode.LEGAL_TERMS_UNAVAILABLE, "Sign-up is not open yet. Please try again later."));
        if (current.getVersionNo() != version) {
            throw PublishedVersions.outdated(type, current.getVersionNo());
        }
        insert(userId, current, source);
    }

    /** A version in force, or one announced (accepting early is allowed); never an older one. */
    void accept(UUID userId, LegalDocumentType type, int version, AcceptanceSource source) {
        Optional<LegalDocument> current = versions.inForce(type);
        Integer currentVersion = current.map(LegalDocument::getVersionNo).orElse(null);
        LegalDocument chosen =
                versions.version(type, version).orElseThrow(() -> PublishedVersions.outdated(type, currentVersion));
        if (currentVersion != null && chosen.getVersionNo() < currentVersion) {
            throw PublishedVersions.outdated(type, currentVersion);
        }
        insert(userId, chosen, source);
    }

    boolean hasAccepted(UUID userId, LegalDocumentType type) {
        return versions.required(type)
                .map(required -> records.highestAccepted(userId, type)
                        .filter(accepted -> accepted >= required)
                        .isPresent())
                .orElse(false); // nothing in force: nothing could have been accepted
    }

    private void insert(UUID userId, LegalDocument document, AcceptanceSource source) {
        Instant now = clock.now();
        records.insertAcceptance(new LegalRecordStore.NewAcceptance(
                UuidV7.generate(now),
                userId,
                document.getId(),
                document.getDocumentType(),
                document.getVersionNo(),
                document.getContentSha256(),
                now,
                source,
                RequestMetadata.current()));
        pending.evictAfterCommit(userId);
    }
}
