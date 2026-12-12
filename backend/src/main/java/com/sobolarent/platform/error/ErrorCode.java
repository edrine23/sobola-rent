package com.sobolarent.platform.error;

/**
 * A stable, machine-readable error identifier: the {@code code} field of every problem response.
 * Clients branch on codes, never on message text.
 *
 * <p>Each module defines an enum {@code <Module>ErrorCode} implementing this, for example
 * {@code IdentityErrorCode.ACCOUNT_LOCKED}. Codes are UPPER_SNAKE_CASE and are never renamed once
 * released, because mobile apps in the field depend on them.
 */
public interface ErrorCode {

    String code();
}
