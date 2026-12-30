package com.sobolarent.legal.web;

import com.sobolarent.legal.application.UserLegalRecords;
import com.sobolarent.legal.domain.ConsentRecord;
import com.sobolarent.legal.domain.ConsentType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/** Everything recorded for one person, newest first. */
record UserLegalRecordsResponse(List<AcceptanceResponse> acceptances, List<ConsentResponse> consents) {

    /** One consent decision. */
    record ConsentResponse(
            @Schema(example = "MARKETING_EMAIL") ConsentType type,
            @Schema(example = "true") boolean granted,
            @Schema(example = "2026-12-30T10:15:00Z") Instant recordedAt,
            @Schema(example = "SETTINGS") String source,
            @Schema(example = "41.210.141.7") String ipAddress,
            @Schema(example = "ANDROID") String clientPlatform) {

        static ConsentResponse of(ConsentRecord record) {
            return new ConsentResponse(
                    record.type(),
                    record.granted(),
                    record.recordedAt(),
                    record.source(),
                    record.ipAddress(),
                    record.clientPlatform());
        }
    }

    static UserLegalRecordsResponse of(UserLegalRecords records) {
        return new UserLegalRecordsResponse(
                records.acceptances().stream().map(AcceptanceResponse::of).toList(),
                records.consents().stream().map(ConsentResponse::of).toList());
    }
}
