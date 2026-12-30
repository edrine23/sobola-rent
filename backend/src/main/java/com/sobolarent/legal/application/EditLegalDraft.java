package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.domain.LegalDocumentRepository;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.support.AdvisoryLocks;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Staff (legal:manage): the one draft per document, edited until it is right, or thrown away. */
@Component
public class EditLegalDraft {

    public static final String AUDIT_SAVED = "legal.draft_saved";
    public static final String AUDIT_DISCARDED = "legal.draft_discarded";

    private final LegalDocumentRepository documents;
    private final AdvisoryLocks locks;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    EditLegalDraft(
            LegalDocumentRepository documents,
            AdvisoryLocks locks,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.documents = documents;
        this.locks = locks;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public LegalDraft view(String slug) {
        LegalDocumentType type = PublishedVersions.type(slug);
        return LegalDraft.of(
                documents.findDraft(type, LegalDocument.DEFAULT_LOCALE).orElseThrow(() -> noDraft(type)));
    }

    /** Creates the draft, or replaces its text. */
    @Transactional
    public LegalDraft save(String slug, String title, String body, String summaryOfChanges) {
        LegalDocumentType type = PublishedVersions.type(slug);
        locks.lock("legal:" + type); // two editors at once must not both create the draft
        Instant now = clock.now();
        String cleanTitle = title.trim();
        String summary = blankToNull(summaryOfChanges);
        LegalDocument draft = documents
                .findDraft(type, LegalDocument.DEFAULT_LOCALE)
                .map(existing -> {
                    existing.edit(cleanTitle, body, summary, now);
                    return existing;
                })
                .orElseGet(() -> documents.save(
                        LegalDocument.draft(UuidV7.generate(now), type, cleanTitle, body, summary, now)));
        documents.flush();
        auditTrail.record(
                currentUser.actor(),
                AUDIT_SAVED,
                "LEGAL_DOCUMENT",
                draft.getId().toString(),
                Map.of("type", type.name(), "sha256", LegalDocument.hash(cleanTitle, body)));
        return LegalDraft.of(draft);
    }

    @Transactional
    public void discard(String slug) {
        LegalDocumentType type = PublishedVersions.type(slug);
        locks.lock("legal:" + type);
        LegalDocument draft =
                documents.findDraft(type, LegalDocument.DEFAULT_LOCALE).orElseThrow(() -> noDraft(type));
        documents.delete(draft);
        auditTrail.record(
                currentUser.actor(),
                AUDIT_DISCARDED,
                "LEGAL_DOCUMENT",
                draft.getId().toString(),
                Map.of("type", type.name()));
    }

    static ApiException noDraft(LegalDocumentType type) {
        return new ApiException.NotFound(
                LegalErrorCode.LEGAL_DRAFT_NOT_FOUND, "There is no draft of the " + PublishedVersions.name(type) + ".");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
