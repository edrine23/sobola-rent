package com.sobolarent.notifications.domain;

/**
 * {@code PENDING → SENDING → SENT | FAILED | EXPIRED}. SENDING goes back to PENDING for a retry,
 * or when the daily SMS cap holds a message until tomorrow.
 */
public enum MessageStatus {
    PENDING,
    SENDING,
    SENT,
    FAILED,
    EXPIRED;

    public boolean isFinished() {
        return this == SENT || this == FAILED || this == EXPIRED;
    }
}
