package com.sobolarent.legal.web;

import com.sobolarent.legal.application.VersionSummary;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** One line of a document's history, without the text. */
record VersionSummaryResponse(
        @Schema(example = "2") int version,
        @Schema(example = "Terms of Service") String title,
        @Schema(example = "true") boolean material,
        @Schema(example = "2026-12-01T00:00:00Z") Instant effectiveAt,
        @Schema(example = "2026-11-17T09:30:00Z") Instant publishedAt,

        @Schema(example = "Clearer refund rules for subscription fees.")
        String summaryOfChanges) {

    static VersionSummaryResponse of(VersionSummary summary) {
        return new VersionSummaryResponse(
                summary.version(),
                summary.title(),
                summary.material(),
                summary.effectiveAt(),
                summary.publishedAt(),
                summary.summaryOfChanges());
    }
}
