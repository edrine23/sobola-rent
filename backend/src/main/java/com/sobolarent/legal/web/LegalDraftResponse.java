package com.sobolarent.legal.web;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.application.LegalDraft;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** The one draft of a document. */
record LegalDraftResponse(
        @Schema(example = "TERMS_OF_SERVICE") LegalDocumentType type,
        @Schema(example = "terms-of-service") String slug,
        @Schema(example = "Terms of Service") String title,

        @Schema(example = "## 1. Who we are\nSobola Rent is…", description = "Markdown")
        String body,

        @Schema(example = "Clearer refund rules for subscription fees.")
        String summaryOfChanges,

        @Schema(example = "2026-12-30T10:15:00Z") Instant updatedAt) {

    static LegalDraftResponse of(LegalDraft draft) {
        return new LegalDraftResponse(
                draft.type(),
                draft.type().slug(),
                draft.title(),
                draft.body(),
                draft.summaryOfChanges(),
                draft.updatedAt());
    }
}
