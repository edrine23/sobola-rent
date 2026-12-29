package com.sobolarent.notifications.delivery;

import com.sobolarent.notifications.domain.DeliveryFailedException;
import com.sobolarent.notifications.domain.EmailSender;
import com.sobolarent.notifications.domain.SmsSender;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;

/**
 * The LOG provider, for development and tests: writes each message to the log (so a developer can
 * read the code) and keeps the last 500 in memory (so tests can). The prod profile refuses to start
 * with it (see {@code NotificationSenderConfig}): codes silently going to a log file would lock
 * every member out of verification and password reset.
 */
@Slf4j
public class LogNotificationSender implements EmailSender, SmsSender {

    private static final int KEEP = 500;

    /** What was "sent". {@code subject} is null for SMS. */
    public record Sent(String channel, String to, String subject, String body) {}

    private final Deque<Sent> sent = new ArrayDeque<>();
    private final Map<String, Deque<DeliveryFailedException>> plannedFailures = new HashMap<>();
    private final AtomicLong ids = new AtomicLong();

    @Override
    public String send(EmailMessage message) {
        failIfPlanned(message.to());
        log.info("[LOG EMAIL] to={} subject=\"{}\"\n{}", message.to(), message.subject(), message.body());
        remember(new Sent("EMAIL", message.to(), message.subject(), message.body()));
        return "log-" + ids.incrementAndGet();
    }

    @Override
    public String send(SmsMessage message) {
        failIfPlanned(message.to());
        log.info("[LOG SMS] to={}\n{}", message.to(), message.text());
        remember(new Sent("SMS", message.to(), null, message.text()));
        return "log-" + ids.incrementAndGet();
    }

    /** For tests: the next {@code times} sends to {@code to} throw {@code failure}, as a real provider might. */
    public synchronized void failNext(String to, int times, DeliveryFailedException failure) {
        Deque<DeliveryFailedException> planned = plannedFailures.computeIfAbsent(to, key -> new ArrayDeque<>());
        for (int i = 0; i < times; i++) {
            planned.add(failure);
        }
    }

    public synchronized List<Sent> sentTo(String to) {
        return sent.stream().filter(message -> message.to().equals(to)).toList();
    }

    public synchronized Optional<Sent> lastTo(String to) {
        return sent.stream().filter(message -> message.to().equals(to)).reduce((first, second) -> second);
    }

    private synchronized void failIfPlanned(String to) {
        Deque<DeliveryFailedException> planned = plannedFailures.get(to);
        if (planned != null && !planned.isEmpty()) {
            throw planned.removeFirst();
        }
    }

    private synchronized void remember(Sent message) {
        if (sent.size() == KEEP) {
            sent.removeFirst();
        }
        sent.addLast(message);
    }
}
