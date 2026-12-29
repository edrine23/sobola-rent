package com.sobolarent.notifications;

import com.sobolarent.platform.support.Masking;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One email or SMS a module wants delivered. Hand it to {@link NotificationsApi#send} inside the
 * transaction that causes it.
 *
 * @param to an email address, or a canonical {@code +256} phone number for SMS
 * @param type stable kind, {@code module.what} (for example {@code identity.verification_code}). It
 *     names the template, is what support sees, and is what metrics are counted by.
 * @param priority CRITICAL for codes and security alerts, which go before everything else
 * @param ttl how long the message is still worth delivering, at most 3 days: a 15-minute code is
 *     useless later, so it is never sent late
 * @param recipientUserId the account it belongs to, for the support view; null when there is none
 * @param args values for the template's {@code {0}}, {@code {1}}, … Pass codes and amounts as
 *     already-formatted strings (a number would get a thousands separator)
 */
public record OutboundMessage(
        MessageChannel channel,
        String to,
        String type,
        MessagePriority priority,
        Duration ttl,
        UUID recipientUserId,
        List<String> args) {

    public static final Duration MAX_TTL = Duration.ofDays(3);
    private static final Pattern TYPE = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");

    public OutboundMessage {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(ttl, "ttl");
        if (to == null || to.isBlank()) {
            throw new IllegalArgumentException("A message needs a recipient");
        }
        if (type == null || type.length() > 60 || !TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("Message type must look like 'module.what' (max 60): " + type);
        }
        if (ttl.isNegative() || ttl.isZero() || ttl.compareTo(MAX_TTL) > 0) {
            throw new IllegalArgumentException("ttl must be positive and at most " + MAX_TTL);
        }
        args = args == null ? List.of() : List.copyOf(args);
    }

    public static OutboundMessage email(
            String to, String type, MessagePriority priority, Duration ttl, UUID recipientUserId, String... args) {
        return new OutboundMessage(MessageChannel.EMAIL, to, type, priority, ttl, recipientUserId, list(args));
    }

    public static OutboundMessage sms(
            String to, String type, MessagePriority priority, Duration ttl, UUID recipientUserId, String... args) {
        return new OutboundMessage(MessageChannel.SMS, to, type, priority, ttl, recipientUserId, list(args));
    }

    /** How the recipient may be shown to staff and in logs. */
    public String maskedRecipient() {
        return channel == MessageChannel.EMAIL ? Masking.email(to) : Masking.phone(to);
    }

    /** Never the arguments: they may hold a one-time code. */
    @Override
    public String toString() {
        return "OutboundMessage[" + type + " " + channel + " to " + maskedRecipient() + "]";
    }

    private static List<String> list(String... args) {
        return args == null ? List.of() : Arrays.asList(args);
    }
}
