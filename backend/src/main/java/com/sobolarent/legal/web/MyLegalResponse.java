package com.sobolarent.legal.web;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.application.MyLegal;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/** The member's legal position: each document, the consents, and every acceptance given. */
record MyLegalResponse(
        List<MyDocumentResponse> documents, ConsentsResponse consents, List<AcceptanceResponse> acceptanceHistory) {

    /** The member's position on one document. */
    record MyDocumentResponse(
            @Schema(example = "TERMS_OF_SERVICE") LegalDocumentType type,
            @Schema(example = "terms-of-service") String slug,

            @Schema(example = "2", description = "The newest version I accepted; null when none")
            Integer acceptedVersion,

            @Schema(example = "2026-12-30T10:15:00Z") Instant acceptedAt,

            @Schema(example = "2", description = "The version in force; null when none is published")
            Integer currentVersion,

            @Schema(example = "false", description = "True: the API is closed to me until I accept")
            boolean required,

            @Schema(description = "An announced version, not in force yet; null when none")
            UpcomingVersionResponse upcoming) {}

    static MyLegalResponse of(MyLegal legal) {
        return new MyLegalResponse(
                legal.documents().stream()
                        .map(document -> new MyDocumentResponse(
                                document.type(),
                                document.type().slug(),
                                document.acceptedVersion(),
                                document.acceptedAt(),
                                document.currentVersion(),
                                document.required(),
                                UpcomingVersionResponse.of(document.upcoming())))
                        .toList(),
                ConsentsResponse.of(legal.consents()),
                legal.acceptanceHistory().stream().map(AcceptanceResponse::of).toList());
    }
}
