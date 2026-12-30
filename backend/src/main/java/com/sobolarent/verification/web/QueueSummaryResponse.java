package com.sobolarent.verification.web;

import com.sobolarent.verification.application.QueueSummary;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** How much is waiting for review. */
record QueueSummaryResponse(
        @Schema(example = "12", description = "Submitted, nobody holds them")
        long waiting,

        @Schema(example = "3", description = "Claimed by an officer (some claims may have run out)")
        long inReview,

        @Schema(example = "2026-12-29T08:15:00Z", description = "The oldest open submission; null when none")
        Instant oldestSubmittedAt) {

    static QueueSummaryResponse of(QueueSummary summary) {
        return new QueueSummaryResponse(summary.waiting(), summary.inReview(), summary.oldestSubmittedAt());
    }
}
