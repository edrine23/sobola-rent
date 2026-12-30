package com.sobolarent.legal.web;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceRecord;
import com.sobolarent.legal.domain.AcceptanceSource;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** One acceptance as recorded. */
record AcceptanceResponse(
        @Schema(example = "TERMS_OF_SERVICE") LegalDocumentType type,
        @Schema(example = "2") int version,

        @Schema(example = "3f5b0c1e9a7d4b2c8e6f1a0b9c8d7e6f5a4b3c2d1e0f9a8b7c6d5e4f3a2b1c0d")
        String contentSha256,

        @Schema(example = "2026-12-30T10:15:00Z") Instant acceptedAt,

        @Schema(example = "SIGNUP", description = "SIGNUP, PROMPT (asked after a change) or APPLICATION")
        AcceptanceSource source,

        @Schema(example = "41.210.141.7") String ipAddress,
        @Schema(example = "ANDROID") String clientPlatform) {

    static AcceptanceResponse of(AcceptanceRecord record) {
        return new AcceptanceResponse(
                record.type(),
                record.version(),
                record.contentSha256(),
                record.acceptedAt(),
                record.source(),
                record.ipAddress(),
                record.clientPlatform());
    }
}
