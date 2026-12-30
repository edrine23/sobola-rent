package com.sobolarent.legal.application;

import com.sobolarent.legal.domain.LegalDocument;
import java.time.Instant;

/** A version published but not in force yet. */
public record UpcomingVersion(int version, Instant effectiveAt, boolean material, String summaryOfChanges) {

    static UpcomingVersion of(LegalDocument document) {
        return new UpcomingVersion(
                document.getVersionNo(),
                document.getEffectiveAt(),
                document.isMaterial(),
                document.getSummaryOfChanges());
    }
}
