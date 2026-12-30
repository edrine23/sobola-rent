package com.sobolarent.verification.domain;

/**
 * SUBMITTED, then IN_REVIEW (claimed), then VERIFIED or REJECTED; VERIFIED can later become REVOKED.
 * An expired claim leaves the row IN_REVIEW, but any officer may take it over.
 */
public enum VerificationStatus {
    SUBMITTED,
    IN_REVIEW,
    VERIFIED,
    REJECTED,
    REVOKED;

    /** Still waiting for a decision. */
    public boolean isOpen() {
        return this == SUBMITTED || this == IN_REVIEW;
    }
}
