package com.sobolarent.identity;

import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.notifications.delivery.LogNotificationSender.Sent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what the LOG sender "delivered" in tests. Messages leave asynchronously after commit, so
 * every read waits briefly for the message to arrive instead of assuming it is already there.
 */
final class SentMessages {

    private static final Pattern CODE = Pattern.compile("\\b(\\d{6})\\b");
    private static final Duration WAIT = Duration.ofSeconds(5);

    private final LogNotificationSender sender;

    SentMessages(LogNotificationSender sender) {
        this.sender = sender;
    }

    /** Waits for message number {@code previousCount + 1} to {@code to} and returns it. */
    Sent next(String to, int previousCount) {
        Instant deadline = Instant.now().plus(WAIT);
        while (Instant.now().isBefore(deadline)) {
            List<Sent> sent = sender.sentTo(to);
            if (sent.size() > previousCount) {
                return sent.get(previousCount);
            }
            pause(25);
        }
        throw new AssertionError("No message number " + (previousCount + 1) + " to " + to + " within " + WAIT);
    }

    /** The 6-digit code in message number {@code previousCount + 1} to {@code to}. */
    String nextCode(String to, int previousCount) {
        Matcher matcher = CODE.matcher(next(to, previousCount).body());
        if (!matcher.find()) {
            throw new AssertionError("The message to " + to + " has no code");
        }
        return matcher.group(1);
    }

    /** Gives an async send time to happen, then checks that nothing more arrived. */
    void assertNothingNew(String to, int previousCount) {
        pause(300);
        List<Sent> sent = sender.sentTo(to);
        if (sent.size() != previousCount) {
            throw new AssertionError("Unexpected message to " + to + ": " + sent.getLast());
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }

    /** The +256 spelling of a {@code 07…} test phone. */
    static String canonical(String localPhone) {
        return "+256" + localPhone.substring(1);
    }

    static String code(String code) {
        return "{\"code\":\"" + code + "\"}";
    }
}
