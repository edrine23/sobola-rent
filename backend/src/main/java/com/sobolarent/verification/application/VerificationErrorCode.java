package com.sobolarent.verification.application;

import com.sobolarent.platform.error.ErrorCode;

/** Error codes of the verification module. Never renamed once released: apps branch on them. */
public enum VerificationErrorCode implements ErrorCode {
    /** 404. No such identity verification. */
    VERIFICATION_NOT_FOUND,
    /** 403. Verify your email address first. */
    EMAIL_NOT_VERIFIED,
    /** 403. Verify your phone number first. */
    PHONE_NOT_VERIFIED,
    /** 409. A submission is already waiting for review (one at a time). */
    VERIFICATION_ALREADY_OPEN,
    /** 409. The identity is already verified. */
    IDENTITY_ALREADY_VERIFIED,
    /** 422. After a DUPLICATE or SUSPECTED_FRAUD rejection, or a revocation: contact support. */
    VERIFICATION_BLOCKED,
    /** 429. Too many submissions in 30 days; see Retry-After. */
    VERIFICATION_SUBMISSION_LIMIT,
    /** 422. Under 18 on the date of birth given. */
    UNDERAGE,
    /** 422. The date of birth is in the future or implausibly long ago. */
    DATE_OF_BIRTH_INVALID,
    /** 422. Staff accounts are not verified as members. */
    STAFF_ACCOUNT_NOT_ELIGIBLE,
    /** 422. Front, back and selfie must be three different uploads. */
    VERIFICATION_FILES_NOT_DISTINCT,
    /** 403. Staff never review their own submission. */
    CANNOT_REVIEW_OWN_VERIFICATION,
    /** 409. Another officer holds this submission. */
    VERIFICATION_CLAIMED_BY_ANOTHER,
    /** 409. Decide only what you have claimed, before the claim runs out. */
    VERIFICATION_CLAIM_REQUIRED,
    /** 409. The submission is not in a state this action applies to. */
    VERIFICATION_STATUS_CONFLICT,
    /** 409. This NIN is already verified on another account: reject it as DUPLICATE. */
    NIN_ALREADY_VERIFIED,
    /** 422. Rejecting with reason OTHER needs a note saying what was wrong. */
    REJECTION_NOTE_REQUIRED;

    @Override
    public String code() {
        return name();
    }
}
