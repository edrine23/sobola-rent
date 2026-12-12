package com.sobolarent.platform.error;

/** Codes that belong to no single module. Module-specific codes live in each module's own enum. */
public enum CommonErrorCode implements ErrorCode {
    /** The request is malformed: unreadable JSON, a bad query parameter, a missing header. */
    REQUEST_INVALID,
    /** One or more fields failed validation; the response lists them under {@code errors}. */
    VALIDATION_FAILED,
    UNAUTHENTICATED,
    FORBIDDEN,
    NOT_FOUND,
    METHOD_NOT_ALLOWED,
    NOT_ACCEPTABLE,
    UNSUPPORTED_MEDIA_TYPE,
    PAYLOAD_TOO_LARGE,
    CONFLICT,
    /** A unique or foreign-key constraint refused the change (SQLSTATE 23505 or 23503). */
    DATA_CONFLICT,
    /** Someone else changed the record first (optimistic locking): reload and try again. */
    CONCURRENT_UPDATE,
    BUSINESS_RULE_VIOLATION,
    /** A password change is required (a temporary password): change it, then retry. */
    PASSWORD_CHANGE_REQUIRED,
    /** Staff actions apply to other accounts, never your own. */
    CANNOT_ACT_ON_OWN_ACCOUNT,
    /** Staff may only act on accounts strictly below their own level. */
    TARGET_NOT_BELOW_YOUR_LEVEL,
    RATE_LIMITED,
    /** This operation needs an {@code Idempotency-Key} header. */
    IDEMPOTENCY_KEY_REQUIRED,
    /** The {@code Idempotency-Key} is not 8-100 letters, digits, '-' or '_'. */
    IDEMPOTENCY_KEY_INVALID,
    /** The key was already used for a different request body: use a new key. */
    IDEMPOTENCY_KEY_REUSED,
    /** The first request with this key is still running: retry shortly with the same key. */
    IDEMPOTENCY_REQUEST_IN_PROGRESS,
    /** A dependency (storage, a provider) is down; retrying later can work. */
    SERVICE_UNAVAILABLE,
    INTERNAL_ERROR;

    @Override
    public String code() {
        return name();
    }
}
