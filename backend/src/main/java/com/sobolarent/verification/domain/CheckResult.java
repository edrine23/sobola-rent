package com.sobolarent.verification.domain;

/**
 * What an automated check against the authority said, for the typed details or for the selfie.
 * It helps the officer and never decides on its own.
 */
public enum CheckResult {
    /** No checker is configured: the officer checks the card by eye. */
    NOT_CHECKED,
    /** The background job still has to ask (or ask again). */
    PENDING,
    MATCH,
    MISMATCH,
    /** The authority has no such person or card. */
    NOT_FOUND,
    /** The check could not be completed (the provider kept failing); review by eye. */
    ERROR;

    /** A final answer: the job will not ask again. */
    public boolean isFinal() {
        return this != PENDING;
    }
}
