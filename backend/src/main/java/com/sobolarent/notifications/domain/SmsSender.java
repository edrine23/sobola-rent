package com.sobolarent.notifications.domain;

import com.sobolarent.platform.support.Masking;

/**
 * Sends one SMS. Adapters: Africa's Talking (prod) and LOG (dev and tests). Every SMS costs money,
 * so callers sit behind send limits and the outbox behind a daily platform cap.
 */
public interface SmsSender {

    /**
     * @param message {@code to} is a canonical {@code +256} number
     * @return the provider's id for the message, or null when it gives none
     * @throws DeliveryFailedException when it was not accepted; {@code permanent} if retrying cannot help
     */
    String send(SmsMessage message);

    record SmsMessage(String to, String text) {

        @Override
        public String toString() {
            return "SmsMessage[to=" + Masking.phone(to) + "]";
        }
    }
}
