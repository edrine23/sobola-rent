package com.sobolarent.verification.application;

import java.time.Instant;

/**
 * How much is waiting for review.
 *
 * @param waiting SUBMITTED, nobody holds them
 * @param inReview IN_REVIEW, claimed (some claims may have run out)
 * @param oldestSubmittedAt the oldest open submission; null when none
 */
public record QueueSummary(long waiting, long inReview, Instant oldestSubmittedAt) {}
