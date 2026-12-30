package com.sobolarent.legal.web;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.application.PublishedDocument;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** One published version of a legal document. */
record LegalDocumentResponse(
        @Schema(example = "TERMS_OF_SERVICE") LegalDocumentType type,
        @Schema(example = "terms-of-service") String slug,

        @Schema(example = "2", description = "Send this when accepting")
        int version,

        @Schema(example = "Terms of Service") String title,

        @Schema(example = "## 1. Who we are\nSobola Rent is…", description = "Markdown")
        String body,

        @Schema(example = "Clearer refund rules for subscription fees.")
        String summaryOfChanges,

        @Schema(example = "true", description = "Everyone had to accept it again")
        boolean material,

        @Schema(example = "2026-12-01T00:00:00Z") Instant effectiveAt,
        @Schema(example = "2026-11-17T09:30:00Z") Instant publishedAt,

        @Schema(
                example = "3f5b0c1e9a7d4b2c8e6f1a0b9c8d7e6f5a4b3c2d1e0f9a8b7c6d5e4f3a2b1c0d",
                description = "SHA-256 of the title, a blank line and the body: what an acceptance proves was read")
        String contentSha256,

        @Schema(example = "false", description = "A development stand-in, never in production")
        boolean placeholder,

        @Schema(description = "The next version, announced but not in force yet; only on `current`, else null")
        UpcomingVersionResponse upcoming) {

    static LegalDocumentResponse of(PublishedDocument document) {
        return new LegalDocumentResponse(
                document.type(),
                document.type().slug(),
                document.version(),
                document.title(),
                document.body(),
                document.summaryOfChanges(),
                document.material(),
                document.effectiveAt(),
                document.publishedAt(),
                document.contentSha256(),
                document.placeholder(),
                UpcomingVersionResponse.of(document.upcoming()));
    }
}
