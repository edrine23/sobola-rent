package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.LegalDocument;
import java.time.Instant;

/**
 * One published version, as anyone may read it.
 *
 * @param contentSha256 SHA-256 of title, blank line, body: what an acceptance proves was read
 * @param upcoming the next version, announced but not in force yet (only with "current")
 */
public record PublishedDocument(
        LegalDocumentType type,
        int version,
        String title,
        String body,
        String summaryOfChanges,
        boolean material,
        Instant effectiveAt,
        Instant publishedAt,
        String contentSha256,
        boolean placeholder,
        UpcomingVersion upcoming) {

    static PublishedDocument of(LegalDocument document, UpcomingVersion upcoming) {
        return new PublishedDocument(
                document.getDocumentType(),
                document.getVersionNo(),
                document.getTitle(),
                document.getBody(),
                document.getSummaryOfChanges(),
                document.isMaterial(),
                document.getEffectiveAt(),
                document.getPublishedAt(),
                document.getContentSha256(),
                document.isPlaceholder(),
                upcoming);
    }
}
