package com.sobolarent.notifications.application;

import com.sobolarent.notifications.MessageChannel;
import com.sobolarent.notifications.MessagePriority;
import com.sobolarent.notifications.config.NotificationProperties;
import com.sobolarent.notifications.config.NotificationSettings;
import com.sobolarent.notifications.domain.DeliveryFailedException;
import com.sobolarent.notifications.domain.EmailSender;
import com.sobolarent.notifications.domain.MessageStatus;
import com.sobolarent.notifications.domain.RetrySchedule;
import com.sobolarent.notifications.domain.SmsSender;
import com.sobolarent.notifications.persistence.OutboxStore;
import com.sobolarent.notifications.persistence.OutboxStore.Claimed;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends claimed messages and records the outcome. Never inside a transaction: a slow SMS gateway
 * must not hold a database connection.
 *
 * <ul>
 *   <li>Sent: content wiped, the provider's id kept.
 *   <li>Failed: retried, given up or expired as {@link RetrySchedule} decides; content wiped when
 *       it finishes.
 *   <li>A NORMAL SMS once the day's platform cap is reached: held until tomorrow. CRITICAL messages
 *       are never held.
 * </ul>
 */
@Slf4j
@Component
public class DeliverMessages {

    static final Duration LEASE = Duration.ofMinutes(2);
    public static final String AUDIT_SMS_CAP_REACHED = "notification.sms_cap_reached";

    private final OutboxStore store;
    private final EmailSender emailSender;
    private final SmsSender smsSender;
    private final PayloadCipher cipher;
    private final BusinessClock clock;
    private final Settings settings;
    private final AuditTrail auditTrail;
    private final MeterRegistry meters;
    private final TransactionTemplate transaction;
    private final int batchSize;
    private final AtomicReference<LocalDate> capAlertedOn = new AtomicReference<>();

    DeliverMessages(
            OutboxStore store,
            @Qualifier("emailSender") EmailSender emailSender,
            @Qualifier("smsSender") SmsSender smsSender,
            PayloadCipher cipher,
            BusinessClock clock,
            Settings settings,
            AuditTrail auditTrail,
            MeterRegistry meters,
            TransactionTemplate transaction,
            NotificationProperties properties) {
        this.store = store;
        this.emailSender = emailSender;
        this.smsSender = smsSender;
        this.cipher = cipher;
        this.clock = clock;
        this.settings = settings;
        this.auditTrail = auditTrail;
        this.meters = meters;
        this.transaction = transaction;
        this.batchSize = properties.batchSize();
    }

    /** The attempt right after commit. Failing here is fine: the poller tries again. */
    @Async
    public void deliverNowAsync(UUID id) {
        try {
            Instant now = clock.now();
            store.claimOne(id, now, now.plus(LEASE)).ifPresent(this::deliver);
        } catch (RuntimeException ex) {
            log.warn("Immediate delivery of message {} failed; the poller will retry it", id, ex);
        }
    }

    /** One poll: claims up to a batch of due messages and sends them. @return how many were claimed */
    public int deliverDue() {
        Instant now = clock.now();
        List<Claimed> claimed = store.claimDue(batchSize, now, now.plus(LEASE));
        claimed.forEach(this::deliver);
        return claimed.size();
    }

    public int batchSize() {
        return batchSize;
    }

    private void deliver(Claimed message) {
        PayloadCipher.Content content;
        try {
            content = cipher.open(message.id(), message.payload());
        } catch (RuntimeException ex) {
            // A changed key, or a payload that was tampered with: nobody can ever send this one.
            finish(message, MessageStatus.FAILED, "The stored message could not be decrypted", "failed");
            return;
        }
        if (message.channel() == MessageChannel.SMS
                && message.priority() == MessagePriority.NORMAL
                && smsCapReached()) {
            Instant tomorrow = clock.startOfDay(clock.today().plusDays(1));
            switch (RetrySchedule.heldByDailyCap(tomorrow, message.expiresAt())) {
                case RetrySchedule.TryAgainAt(Instant at) -> {
                    store.postpone(message, at, "Held back by the daily SMS cap");
                    count(message, "postponed");
                }
                default ->
                    finish(
                            message,
                            MessageStatus.EXPIRED,
                            "Held back by the daily SMS cap until it expired",
                            "expired");
            }
            return;
        }
        try {
            String providerId = switch (message.channel()) {
                case EMAIL ->
                    emailSender.send(new EmailSender.EmailMessage(content.to(), content.subject(), content.body()));
                case SMS -> smsSender.send(new SmsSender.SmsMessage(content.to(), content.body()));
            };
            store.markSent(message, providerId, clock.now());
            count(message, "sent");
        } catch (DeliveryFailedException ex) {
            failed(message, ex.isPermanent(), ex.getMessage());
        } catch (RuntimeException ex) {
            log.warn("Sender error for message {} ({})", message.id(), message.type(), ex);
            failed(message, false, "Unexpected sender error: " + ex.getClass().getSimpleName());
        }
    }

    private void failed(Claimed message, boolean permanent, String error) {
        Instant now = clock.now();
        switch (RetrySchedule.afterFailure(permanent, message.attempts(), now, message.expiresAt())) {
            case RetrySchedule.GiveUp() -> {
                finish(message, MessageStatus.FAILED, error, "failed");
                log.warn(
                        "Message {} ({}, {}) failed for good after {} attempt(s): {}",
                        message.id(),
                        message.type(),
                        message.channel(),
                        message.attempts(),
                        error);
            }
            case RetrySchedule.Expire() -> finish(message, MessageStatus.EXPIRED, error, "expired");
            case RetrySchedule.TryAgainAt(Instant at) -> {
                store.scheduleRetry(message, at, error);
                count(message, "retry");
            }
        }
    }

    private void finish(Claimed message, MessageStatus status, String error, String outcome) {
        store.finish(message, status, error, clock.now());
        count(message, outcome);
    }

    private boolean smsCapReached() {
        LocalDate today = clock.today();
        int cap = settings.get(NotificationSettings.SMS_DAILY_CAP);
        boolean reached = store.countSmsSentSince(clock.startOfDay(today)) >= cap;
        if (reached && !today.equals(capAlertedOn.getAndSet(today))) {
            log.error(
                    "The daily SMS cap of {} is reached: non-critical SMS wait until tomorrow. "
                            + "Check for SMS pumping before raising {}.",
                    cap,
                    NotificationSettings.SMS_DAILY_CAP.key());
            try {
                // Delivery runs outside transactions; the audit entry gets a short one of its own.
                transaction.executeWithoutResult(status -> auditTrail.record(
                        Actor.system(),
                        AUDIT_SMS_CAP_REACHED,
                        "SETTING",
                        NotificationSettings.SMS_DAILY_CAP.key(),
                        Map.of("cap", cap, "day", today.toString())));
            } catch (RuntimeException ex) {
                log.error("Could not audit the SMS cap alert", ex); // the alert must never block delivery
            }
        }
        return reached;
    }

    private void count(Claimed message, String outcome) {
        meters.counter("sobola.notifications", "channel", message.channel().name(), "outcome", outcome)
                .increment();
    }
}
