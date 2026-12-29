package com.sobolarent.notifications;

import java.util.UUID;

/**
 * How other modules send email and SMS.
 *
 * <p>Call {@link #send} inside the transaction of the change that causes the message: the message
 * is stored in that transaction, so it leaves if and only if the change commits. A rolled-back
 * sign-up sends nothing; a committed one never loses its code, even if the server dies the next
 * moment. Delivery happens after commit, off the request thread, with retries.
 *
 * <pre>
 * notifications.send(OutboundMessage.sms(phone, "identity.verification_code",
 *         MessagePriority.CRITICAL, Duration.ofMinutes(15), userId, code));
 * </pre>
 *
 * <p>The text comes from {@code messages.properties}: {@code notification.<type>.sms}, or {@code
 * notification.<type>.email.subject} and {@code notification.<type>.email.body}, filled with the
 * message's arguments. A missing template fails the call at once.
 */
public interface NotificationsApi {

    /**
     * Joins the caller's transaction (or makes its own when there is none).
     *
     * @return the id of the queued message
     * @throws IllegalArgumentException when the template for the message's type and channel is missing
     */
    UUID send(OutboundMessage message);
}
