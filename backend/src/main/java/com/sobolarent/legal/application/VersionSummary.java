package com.sobolarent.legal.application;

import com.sobolarent.legal.domain.LegalDocument;
import java.time.Instant;

/** One line of a document's history, without the text. */
public record VersionSummary(
        int version,
        String title,
        boolean material,
        Instant effectiveAt,
        Instant publishedAt,
        String summaryOfChanges) {

    static VersionSummary of(LegalDocument document) {
        return new VersionSummary(
                document.getVersionNo(),
                document.getTitle(),
                document.isMaterial(),
                document.getEffectiveAt(),
                document.getPublishedAt(),
                document.getSummaryOfChanges());
    }
}
