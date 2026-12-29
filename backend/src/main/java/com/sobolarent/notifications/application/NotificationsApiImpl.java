package com.sobolarent.notifications.application;

import com.sobolarent.notifications.MessageChannel;
import com.sobolarent.notifications.NotificationsApi;
import com.sobolarent.notifications.OutboundMessage;
import com.sobolarent.notifications.persistence.OutboxStore;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Queues a message: renders its text from {@code messages.properties}, seals it, and stores it in
 * the caller's transaction. After commit, one immediate attempt runs off the request thread (codes
 * arrive in seconds); the poller picks up whatever is still due.
 *
 * <p>Text is English for now; Luganda and Swahili come with the member's language preference.
 */
@Component
class NotificationsApiImpl implements NotificationsApi {

    static final String KEY_PREFIX = "notification.";

    private final OutboxStore store;
    private final DeliverMessages deliverMessages;
    private final PayloadCipher cipher;
    private final MessageSource messages;
    private final BusinessClock clock;

    NotificationsApiImpl(
            OutboxStore store,
            DeliverMessages deliverMessages,
            PayloadCipher cipher,
            MessageSource messages,
            BusinessClock clock) {
        this.store = store;
        this.deliverMessages = deliverMessages;
        this.cipher = cipher;
        this.messages = messages;
        this.clock = clock;
    }

    @Override
    @Transactional
    public UUID send(OutboundMessage message) {
        PayloadCipher.Content content = render(message);
        Instant now = clock.now();
        UUID id = UuidV7.generate(now);
        store.insert(
                id,
                message.channel(),
                message.priority(),
                message.type(),
                message.recipientUserId(),
                message.maskedRecipient(),
                cipher.seal(id, content),
                now,
                now.plus(message.ttl()));
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deliverMessages.deliverNowAsync(id);
            }
        });
        return id;
    }

    private PayloadCipher.Content render(OutboundMessage message) {
        String base = KEY_PREFIX + message.type();
        Object[] args = message.args().toArray();
        if (message.channel() == MessageChannel.SMS) {
            return new PayloadCipher.Content(message.to(), null, text(base + ".sms", args));
        }
        return new PayloadCipher.Content(
                message.to(), text(base + ".email.subject", args), text(base + ".email.body", args));
    }

    private String text(String key, Object[] args) {
        try {
            return messages.getMessage(key, args, Locale.ENGLISH);
        } catch (NoSuchMessageException ex) {
            throw new IllegalArgumentException("No message template '" + key + "' in messages.properties", ex);
        }
    }
}
