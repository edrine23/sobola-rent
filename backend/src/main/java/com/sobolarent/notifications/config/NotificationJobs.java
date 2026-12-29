package com.sobolarent.notifications.config;

import com.sobolarent.notifications.application.DeliverMessages;
import com.sobolarent.notifications.application.MaintainOutbox;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The outbox's background jobs. Crons are in {@code app.notifications.jobs.*}; the test profile
 * turns them off and tests call these methods directly.
 *
 * <ul>
 *   <li><b>poll</b>, every 5 s on EVERY server: claims due messages. No ShedLock: {@code SKIP
 *       LOCKED} already gives each message to exactly one worker, so servers share the queue.
 *   <li><b>maintain</b>, every 10 min on ONE server (ShedLock): expiry and history clean-up.
 * </ul>
 */
@Slf4j
@Component
public class NotificationJobs {

    /** At most this many full batches per poll, so one poll never runs for minutes. */
    static final int MAX_ROUNDS_PER_POLL = 50;

    private final DeliverMessages deliverMessages;
    private final MaintainOutbox maintainOutbox;

    NotificationJobs(DeliverMessages deliverMessages, MaintainOutbox maintainOutbox) {
        this.deliverMessages = deliverMessages;
        this.maintainOutbox = maintainOutbox;
    }

    @Scheduled(cron = "${app.notifications.jobs.poll-cron:*/5 * * * * *}", zone = "UTC")
    public void poll() {
        try {
            // Keep going while full batches come back, so a backlog drains without waiting 5 s per batch.
            int rounds = 0;
            while (deliverMessages.deliverDue() == deliverMessages.batchSize() && ++rounds < MAX_ROUNDS_PER_POLL) {
                // next batch
            }
        } catch (RuntimeException ex) {
            log.error("Outbox poll failed", ex);
        }
    }

    @Scheduled(cron = "${app.notifications.jobs.maintenance-cron:0 */10 * * * *}", zone = "UTC")
    @SchedulerLock(name = "notifications.outbox-maintenance", lockAtMostFor = "PT9M", lockAtLeastFor = "PT30S")
    public void maintain() {
        maintainOutbox.handle();
    }
}
