package com.sobolarent.notifications.domain;

/**
 * A sender could not deliver a message. {@code permanent} means trying again cannot help (an
 * invalid number, a refused address); anything else is retried with backoff.
 *
 * <p>The message must never contain the recipient or the body: it is stored as {@code last_error}
 * and shown to support.
 */
public class DeliveryFailedException extends RuntimeException {

    private final boolean permanent;

    public DeliveryFailedException(boolean permanent, String reason) {
        super(reason);
        this.permanent = permanent;
    }

    public DeliveryFailedException(boolean permanent, String reason, Throwable cause) {
        super(reason, cause);
        this.permanent = permanent;
    }

    public static DeliveryFailedException permanent(String reason) {
        return new DeliveryFailedException(true, reason);
    }

    public static DeliveryFailedException transientFailure(String reason) {
        return new DeliveryFailedException(false, reason);
    }

    public boolean isPermanent() {
        return permanent;
    }
}
