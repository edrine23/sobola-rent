package com.sobolarent.legal.web;

import com.sobolarent.legal.application.UpcomingVersion;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** A version published but not in force yet. */
record UpcomingVersionResponse(
        @Schema(example = "3") int version,

        @Schema(example = "2027-01-15T00:00:00Z", description = "When it takes effect")
        Instant effectiveAt,

        @Schema(example = "true", description = "Everyone must accept it once it takes effect")
        boolean material,

        @Schema(example = "Clearer refund rules for subscription fees.")
        String summaryOfChanges) {

    static UpcomingVersionResponse of(UpcomingVersion upcoming) {
        return upcoming == null
                ? null
                : new UpcomingVersionResponse(
                        upcoming.version(), upcoming.effectiveAt(), upcoming.material(), upcoming.summaryOfChanges());
    }
}
