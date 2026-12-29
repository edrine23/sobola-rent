package com.sobolarent.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.sobolarent.notifications.application.DeliverMessages;
import com.sobolarent.notifications.config.NotificationJobs;
import com.sobolarent.notifications.config.NotificationSettings;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.notifications.domain.DeliveryFailedException;
import com.sobolarent.notifications.domain.RetrySchedule;
import com.sobolarent.notifications.persistence.OutboxStore;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** The outbox: never lost, never sent twice by two workers, never late, never readable at rest. */
class OutboxIntegrationTest extends AbstractIntegrationTest {

    private static final Duration LEASE = Duration.ofMinutes(2);

    @Autowired
    NotificationsApi notifications;

    @Autowired
    DeliverMessages deliverMessages;

    @Autowired
    OutboxStore store;

    @Autowired
    NotificationJobs jobs;

    @Autowired
    LogNotificationSender sender;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    Settings settings;

    @Autowired
    BusinessClock clock;

    private static String email() {
        return "outbox." + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L) + "@example.com";
    }

    private static String phone() {
        return "+25670" + String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000));
    }

    private static OutboundMessage mail(String to, String name, MessagePriority priority, Duration ttl) {
        return OutboundMessage.email(to, "test.message", priority, ttl, null, name);
    }

    private static OutboundMessage sms(String to, String code, MessagePriority priority, Duration ttl) {
        return OutboundMessage.sms(to, "test.message", priority, ttl, null, code);
    }

    private UUID queueCommitted(OutboundMessage message) {
        return transaction.execute(status -> notifications.send(message));
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.queryForMap("SELECT * FROM outbound_message WHERE id = ?", id);
    }

    private int count(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM outbound_message WHERE id = ?", Integer.class, id);
    }

    /** Waits for the after-commit attempt to finish (it runs on another thread). */
    private Map<String, Object> settled(UUID id) {
        return await().atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(25))
                .until(
                        () -> row(id),
                        row -> !"SENDING".equals(row.get("status")) && ((Integer) row.get("attempts")) > 0);
    }

    private void makeDue(UUID id) {
        jdbc.update("UPDATE outbound_message SET next_attempt_at = now() - interval '1 second' WHERE id = ?", id);
    }

    @Test
    void aCommittedMessageIsRenderedSentAndItsContentWiped() {
        String to = email();

        UUID id = queueCommitted(mail(to, "Akello", MessagePriority.CRITICAL, Duration.ofMinutes(15)));

        Map<String, Object> row = settled(id);
        assertThat(row.get("status")).isEqualTo("SENT");
        assertThat(row.get("payload")).isNull();
        assertThat(row.get("finished_at")).isNotNull();
        assertThat((String) row.get("provider_message_id")).startsWith("log-");
        assertThat(row.get("recipient_masked")).asString().doesNotContain(to).contains("@example.com");
        assertThat(sender.lastTo(to)).hasValueSatisfying(sent -> {
            assertThat(sent.subject()).isEqualTo("Test subject Akello");
            assertThat(sent.body()).isEqualTo("Hello Akello,\nthis is a test.");
        });
    }

    @Test
    void anSmsUsesItsSmsTemplate() {
        String to = phone();

        settled(queueCommitted(sms(to, "482913", MessagePriority.CRITICAL, Duration.ofMinutes(15))));

        assertThat(sender.lastTo(to)).hasValueSatisfying(sent -> {
            assertThat(sent.channel()).isEqualTo("SMS");
            assertThat(sent.body()).isEqualTo("Sobola Rent test 482913");
        });
    }

    @Test
    void outsideATransactionTheMessageIsStillQueuedAndSent() {
        String to = email();

        UUID id = notifications.send(mail(to, "Okello", MessagePriority.NORMAL, Duration.ofHours(1)));

        assertThat(settled(id).get("status")).isEqualTo("SENT");
    }

    @Test
    void aMissingTemplateFailsTheCallAtOnce() {
        assertThatThrownBy(() -> notifications.send(OutboundMessage.sms(
                        phone(), "test.missing", MessagePriority.NORMAL, Duration.ofHours(1), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("notification.test.missing.sms");
    }

    @Test
    void whileQueuedTheContentIsEncrypted() {
        String to = email();
        transaction.executeWithoutResult(status -> {
            UUID id = notifications.send(mail(to, "771204", MessagePriority.CRITICAL, Duration.ofMinutes(15)));
            byte[] payload = (byte[]) row(id).get("payload");
            String raw = new String(payload, StandardCharsets.ISO_8859_1);
            assertThat(raw).doesNotContain("771204").doesNotContain(to);
            status.setRollbackOnly();
        });
    }

    @Test
    void aPayloadCopiedIntoAnotherRowCannotBeSent() {
        String first = email();
        String second = email();
        sender.failNext(first, 1, DeliveryFailedException.transientFailure("down"));
        sender.failNext(second, 1, DeliveryFailedException.transientFailure("down"));
        UUID a = queueCommitted(mail(first, "a", MessagePriority.NORMAL, Duration.ofHours(1)));
        UUID b = queueCommitted(mail(second, "b", MessagePriority.NORMAL, Duration.ofHours(1)));
        settled(a);
        settled(b);
        jdbc.update(
                "UPDATE outbound_message SET payload = (SELECT payload FROM outbound_message WHERE id = ?) "
                        + "WHERE id = ?",
                a,
                b);
        makeDue(b);

        deliverMessagesUntilFinished(b);

        assertThat(row(b).get("status")).isEqualTo("FAILED");
        assertThat(row(b).get("last_error")).isEqualTo("The stored message could not be decrypted");
        assertThat(sender.sentTo(first)).isEmpty();
    }

    private void deliverMessagesUntilFinished(UUID id) {
        await().atMost(Duration.ofSeconds(5)).until(() -> {
            deliverMessages.deliverDue();
            return row(id).get("finished_at") != null;
        });
    }

    @Test
    void aRolledBackTransactionSendsNothing() throws Exception {
        String to = email();

        UUID id = transaction.execute(status -> {
            UUID queued = notifications.send(mail(to, "never", MessagePriority.CRITICAL, Duration.ofMinutes(15)));
            status.setRollbackOnly();
            return queued;
        });

        Thread.sleep(300);
        assertThat(sender.sentTo(to)).isEmpty();
        assertThat(count(id)).isZero();
    }

    @Test
    void aTemporaryFailureIsRetriedWithBackoff() {
        String to = email();
        sender.failNext(to, 1, DeliveryFailedException.transientFailure("SMTP 451 try later"));

        UUID id = queueCommitted(mail(to, "x", MessagePriority.NORMAL, Duration.ofHours(24)));

        Map<String, Object> afterFirst = settled(id);
        assertThat(afterFirst.get("status")).isEqualTo("PENDING");
        assertThat(afterFirst.get("attempts")).isEqualTo(1);
        assertThat(afterFirst.get("last_error")).isEqualTo("SMTP 451 try later");
        assertThat(afterFirst.get("payload")).isNotNull();
        Instant next = ((Timestamp) afterFirst.get("next_attempt_at")).toInstant();
        assertThat(next).isBetween(clock.now().plusSeconds(20), clock.now().plusSeconds(31));

        // Not due yet: the poller leaves it alone.
        deliverMessages.deliverDue();
        assertThat(row(id).get("attempts")).isEqualTo(1);

        makeDue(id);
        jobs.poll();
        assertThat(row(id).get("status")).isEqualTo("SENT");
        assertThat(row(id).get("attempts")).isEqualTo(2);
        assertThat(sender.sentTo(to)).hasSize(1);
    }

    @Test
    void aPermanentFailureStopsAtOnce() {
        String to = phone();
        sender.failNext(to, 1, DeliveryFailedException.permanent("InvalidPhoneNumber (403)"));

        UUID id = queueCommitted(sms(to, "x", MessagePriority.CRITICAL, Duration.ofMinutes(15)));

        Map<String, Object> row = settled(id);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat(row.get("payload")).isNull();
        assertThat(row.get("last_error")).isEqualTo("InvalidPhoneNumber (403)");
    }

    @Test
    void afterEightFailuresAMessageIsGivenUp() {
        String to = email();
        sender.failNext(to, 8, DeliveryFailedException.transientFailure("still down"));
        UUID id = queueCommitted(mail(to, "x", MessagePriority.NORMAL, Duration.ofDays(3)));
        settled(id);

        for (int attempt = 2; attempt <= 8; attempt++) {
            makeDue(id);
            deliverMessages.deliverDue();
        }

        assertThat(row(id).get("status")).isEqualTo("FAILED");
        assertThat(row(id).get("attempts")).isEqualTo(RetrySchedule.MAX_ATTEMPTS);
        assertThat(row(id).get("payload")).isNull();
        assertThat(sender.sentTo(to)).isEmpty();
    }

    @Test
    void aCodeIsNeverDeliveredLate() {
        String to = email();
        sender.failNext(to, 1, DeliveryFailedException.transientFailure("down"));

        // The next try would be in 30 s, after the code expired: expire now instead.
        UUID id = queueCommitted(mail(to, "code", MessagePriority.CRITICAL, Duration.ofSeconds(20)));

        assertThat(settled(id).get("status")).isEqualTo("EXPIRED");
        assertThat(row(id).get("payload")).isNull();
    }

    @Test
    void maintenanceExpiresWhatWaitedTooLongAndDeletesOldHistory() {
        String to = email();
        sender.failNext(to, 1, DeliveryFailedException.transientFailure("down"));
        UUID waiting = queueCommitted(mail(to, "x", MessagePriority.NORMAL, Duration.ofHours(1)));
        settled(waiting);
        jdbc.update(
                "UPDATE outbound_message SET created_at = now() - interval '2 hours', "
                        + "expires_at = now() - interval '1 hour' WHERE id = ?",
                waiting);
        UUID old = queueCommitted(mail(email(), "x", MessagePriority.NORMAL, Duration.ofHours(1)));
        settled(old);
        jdbc.update(
                "UPDATE outbound_message SET created_at = now() - interval '200 days', "
                        + "expires_at = now() - interval '199 days', finished_at = now() - interval '200 days' "
                        + "WHERE id = ?",
                old);
        UUID recent = queueCommitted(mail(email(), "x", MessagePriority.NORMAL, Duration.ofHours(1)));
        settled(recent);

        jobs.maintain();

        assertThat(row(waiting).get("status")).isEqualTo("EXPIRED");
        assertThat(row(waiting).get("payload")).isNull();
        assertThat(count(old)).isZero();
        assertThat(count(recent)).isOne();
    }

    @Test
    void criticalMessagesGoFirst() {
        String normalTo = email();
        String criticalTo = email();
        sender.failNext(normalTo, 1, DeliveryFailedException.transientFailure("down"));
        sender.failNext(criticalTo, 1, DeliveryFailedException.transientFailure("down"));
        UUID normal = queueCommitted(mail(normalTo, "x", MessagePriority.NORMAL, Duration.ofHours(1)));
        UUID critical = queueCommitted(mail(criticalTo, "x", MessagePriority.CRITICAL, Duration.ofHours(1)));
        settled(normal);
        settled(critical);
        // Everything else that may be due belongs to other tests; push it out of the way.
        jdbc.update(
                "UPDATE outbound_message SET next_attempt_at = now() + interval '1 hour' "
                        + "WHERE status = 'PENDING' AND id NOT IN (?, ?)",
                normal,
                critical);
        jdbc.update("UPDATE outbound_message SET next_attempt_at = now() - interval '10 minutes' WHERE id = ?", normal);
        jdbc.update("UPDATE outbound_message SET next_attempt_at = now() - interval '1 second' WHERE id = ?", critical);

        List<OutboxStore.Claimed> first = transaction.execute(
                status -> store.claimDue(1, clock.now(), clock.now().plus(LEASE)));

        assertThat(first).extracting(OutboxStore.Claimed::id).containsExactly(critical);
    }

    @Test
    void anAbandonedClaimIsPickedUpAgainOnceItsLeaseRunsOut() {
        String to = email();
        sender.failNext(to, 1, DeliveryFailedException.transientFailure("down"));
        UUID id = queueCommitted(mail(to, "x", MessagePriority.NORMAL, Duration.ofHours(1)));
        settled(id);
        // A worker claimed it and died mid-send: SENDING, lease already over.
        jdbc.update(
                "UPDATE outbound_message SET status = 'SENDING', lease_until = now() - interval '1 second' "
                        + "WHERE id = ?",
                id);

        deliverMessages.deliverDue();

        assertThat(row(id).get("status")).isEqualTo("SENT");
        assertThat(sender.sentTo(to)).hasSize(1);
    }

    @Test
    void twoWorkersNeverSendTheSameMessage() throws Exception {
        List<String> recipients = new ArrayList<>();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            String to = email();
            recipients.add(to);
            sender.failNext(to, 1, DeliveryFailedException.transientFailure("down"));
            ids.add(queueCommitted(mail(to, "x", MessagePriority.NORMAL, Duration.ofHours(1))));
        }
        for (UUID id : ids) {
            settled(id);
            makeDue(id);
        }

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> workers = new ArrayList<>();
            for (int w = 0; w < 4; w++) {
                workers.add(pool.submit(() -> {
                    start.await();
                    for (int round = 0; round < 5; round++) {
                        deliverMessages.deliverDue();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> worker : workers) {
                worker.get();
            }
        }

        for (String to : recipients) {
            assertThat(sender.sentTo(to)).as(to).hasSize(1);
        }
    }

    @Test
    void theDailySmsCapHoldsNormalSmsButNeverCodes() {
        settings.set(NotificationSettings.SMS_DAILY_CAP, 1, Actor.system());
        try {
            // Other tests may have sent SMS today; make sure at least one counts.
            settled(queueCommitted(sms(phone(), "1", MessagePriority.CRITICAL, Duration.ofMinutes(15))));

            String reminder = phone();
            UUID held = queueCommitted(sms(reminder, "reminder", MessagePriority.NORMAL, Duration.ofDays(2)));
            UUID urgent = queueCommitted(sms(phone(), "2", MessagePriority.CRITICAL, Duration.ofMinutes(15)));

            assertThat(settled(urgent).get("status")).isEqualTo("SENT");
            Map<String, Object> heldRow = await().atMost(Duration.ofSeconds(5))
                    .until(() -> row(held), row -> "Held back by the daily SMS cap".equals(row.get("last_error")));
            assertThat(heldRow.get("status")).isEqualTo("PENDING");
            assertThat(heldRow.get("attempts")).isEqualTo(0); // waiting is not a failed attempt
            assertThat(((Timestamp) heldRow.get("next_attempt_at")).toInstant())
                    .isEqualTo(clock.startOfDay(clock.today().plusDays(1)));
            assertThat(sender.sentTo(reminder)).isEmpty();
            assertThat(jdbc.queryForObject(
                            "SELECT count(*) FROM audit_log WHERE action = ? AND occurred_at > now() - interval '1 day'",
                            Integer.class,
                            DeliverMessages.AUDIT_SMS_CAP_REACHED))
                    .isPositive();
        } finally {
            settings.reset(NotificationSettings.SMS_DAILY_CAP, Actor.system());
        }
    }

    @Test
    void aNormalSmsThatWouldBeStaleTomorrowExpiresUnderTheCap() {
        settings.set(NotificationSettings.SMS_DAILY_CAP, 1, Actor.system());
        try {
            settled(queueCommitted(sms(phone(), "1", MessagePriority.CRITICAL, Duration.ofMinutes(15))));

            UUID id = queueCommitted(sms(phone(), "soon", MessagePriority.NORMAL, Duration.ofMinutes(5)));

            assertThat(settled(id).get("status")).isEqualTo("EXPIRED");
        } finally {
            settings.reset(NotificationSettings.SMS_DAILY_CAP, Actor.system());
        }
    }
}
