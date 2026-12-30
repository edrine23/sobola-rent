package com.sobolarent.verification.domain;

/** Why a submission was rejected. Two of them close self-service resubmission. */
public enum RejectionReason {
    BLURRY_DOCUMENT,
    NAME_MISMATCH,
    DOB_MISMATCH,
    EXPIRED_DOCUMENT,
    SELFIE_MISMATCH,
    /** The NIN is already verified on another account. */
    DUPLICATE,
    SUSPECTED_FRAUD,
    /** Needs a note saying what was wrong. */
    OTHER;

    /** After these the member must go through support; a new submission is refused. */
    public boolean blocksResubmission() {
        return this == DUPLICATE || this == SUSPECTED_FRAUD;
    }
}
