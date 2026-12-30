package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceRecord;
import java.time.Instant;
import java.util.List;

/** The member's own legal position: each document, their consents, and every acceptance they gave. */
public record MyLegal(List<MyDocument> documents, ConsentChoices consents, List<AcceptanceRecord> acceptanceHistory) {

    /**
     * The member's position on one document.
     *
     * @param required true when the API is closed to them until they accept
     */
    public record MyDocument(
            LegalDocumentType type,
            Integer acceptedVersion,
            Instant acceptedAt,
            Integer currentVersion,
            boolean required,
            UpcomingVersion upcoming) {}
}
