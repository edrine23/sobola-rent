package com.sobolarent.notifications;

/**
 * CRITICAL messages (one-time codes, security alerts) are always sent before NORMAL ones and are
 * never held back by the daily SMS cap. Everything else is NORMAL.
 */
public enum MessagePriority {
    CRITICAL,
    NORMAL
}
