package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.LegalDocument;
import java.time.Instant;

/** The one draft of a document, as staff edit it. */
public record LegalDraft(
        LegalDocumentType type, String title, String body, String summaryOfChanges, Instant updatedAt) {

    static LegalDraft of(LegalDocument draft) {
        return new LegalDraft(
                draft.getDocumentType(),
                draft.getTitle(),
                draft.getBody(),
                draft.getSummaryOfChanges(),
                draft.getUpdatedAt());
    }
}
