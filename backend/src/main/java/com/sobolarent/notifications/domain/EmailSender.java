package com.sobolarent.notifications.domain;

import com.sobolarent.platform.support.Masking;

/**
 * Sends one email. Adapters: SMTP (Amazon SES in prod, Mailpit in dev) and LOG (dev and tests).
 *
 * <p>Called only by the outbox, after commit, off the request thread and outside any transaction.
 */
public interface EmailSender {

    /**
     * @return the provider's id for the message, or null when it gives none
     * @throws DeliveryFailedException when it was not accepted; {@code permanent} if retrying cannot help
     */
    String send(EmailMessage message);

    record EmailMessage(String to, String subject, String body) {

        @Override
        public String toString() {
            return "EmailMessage[to=" + Masking.email(to) + ", subject=" + subject + "]";
        }
    }
}
