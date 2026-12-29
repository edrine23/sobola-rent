package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.DeliveryChannel;
import com.sobolarent.identity.domain.StaffInvitation;
import com.sobolarent.identity.domain.VerificationPurpose;
import com.sobolarent.notifications.MessagePriority;
import com.sobolarent.notifications.NotificationsApi;
import com.sobolarent.notifications.OutboundMessage;
import com.sobolarent.platform.support.Masking;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The messages identity sends, and the one way to queue them. The words are in
 * {@code messages.properties} under {@code notification.identity.*}; every code message says how
 * long it lasts and that staff never ask for it (the most common scam is "a Sobola agent" asking).
 *
 * <p>Messages go to the notification outbox inside the caller's transaction, so they leave if and
 * only if it commits. All are CRITICAL: codes and security alerts go before everything else.
 */
@Component
class IdentityMessages {

    static final String VERIFICATION_CODE = "identity.verification_code";
    static final String EMAIL_CHANGE_CODE = "identity.email_change_code";
    static final String PASSWORD_RESET_CODE = "identity.password_reset_code";
    static final String PASSWORD_CHANGED = "identity.password_changed";
    static final String EMAIL_CHANGED = "identity.email_changed";
    static final String PHONE_CHANGED = "identity.phone_changed";
    static final String STAFF_INVITATION = "identity.staff_invitation";
    static final String PHONE_RELEASED = "identity.phone_released";

    /** A security alert is still worth reading a day later; after that it is noise. */
    static final Duration ALERT_TTL = Duration.ofHours(24);

    /** Dates in messages, in Kampala time: "29 Dec 2026, 14:05". */
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

    private final NotificationsApi notifications;
    private final BusinessClock clock;

    IdentityMessages(NotificationsApi notifications, BusinessClock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    /** A one-time code. Arguments: the code, then its lifetime in minutes. */
    void code(UUID userId, VerificationPurpose purpose, DeliveryChannel channel, String to, String code) {
        String type = switch (purpose) {
            case PASSWORD_RESET -> PASSWORD_RESET_CODE;
            case EMAIL_CHANGE -> EMAIL_CHANGE_CODE;
            default -> VERIFICATION_CODE;
        };
        send(userId, type, VerificationCodes.TTL, channel, to, code, String.valueOf(VerificationCodes.TTL.toMinutes()));
    }

    /** "Your password was changed": the real owner's alarm if it was not them. Argument: when. */
    void passwordChanged(UUID userId, DeliveryChannel channel, String to) {
        send(userId, PASSWORD_CHANGED, ALERT_TTL, channel, to, now());
    }

    /**
     * Sent to the OLD email or phone after a confirmed change. Arguments: the new value, masked, then
     * when.
     */
    void contactChanged(UUID userId, DeliveryChannel changed, String oldValue, String newValue) {
        String masked = changed == DeliveryChannel.EMAIL ? Masking.email(newValue) : Masking.phone(newValue);
        send(
                userId,
                changed == DeliveryChannel.EMAIL ? EMAIL_CHANGED : PHONE_CHANGED,
                ALERT_TTL,
                changed,
                oldValue,
                masked,
                now());
    }

    /** The link to choose a first password. Arguments: first name, link, expiry. */
    void staffInvitation(UUID userId, String to, String firstName, String link, Instant expiresAt) {
        send(
                userId,
                STAFF_INVITATION,
                StaffInvitation.TTL,
                DeliveryChannel.EMAIL,
                to,
                firstName,
                link,
                WHEN.format(expiresAt.atZone(clock.zone())));
    }

    /** The number left the account because the network gave it to someone else. Argument: the number, masked. */
    void phoneReleased(UUID userId, String to, String releasedPhone) {
        send(userId, PHONE_RELEASED, ALERT_TTL, DeliveryChannel.EMAIL, to, Masking.phone(releasedPhone));
    }

    private String now() {
        return WHEN.format(clock.now().atZone(clock.zone()));
    }

    private void send(UUID userId, String type, Duration ttl, DeliveryChannel channel, String to, String... args) {
        notifications.send(
                channel == DeliveryChannel.EMAIL
                        ? OutboundMessage.email(to, type, MessagePriority.CRITICAL, ttl, userId, args)
                        : OutboundMessage.sms(to, type, MessagePriority.CRITICAL, ttl, userId, args));
    }
}
