package com.sobolarent.platform.scheduling;

import com.sobolarent.platform.idempotency.Idempotency;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The platform's own housekeeping jobs. Crons are in {@code app.platform.jobs.*}. */
@Slf4j
@Component
public class PlatformJobs {

    /**
     * A module event whose listener failed (or whose server stopped mid-way) is retried once it is
     * this old. Listeners must therefore cope with running twice.
     */
    static final Duration RESUBMIT_EVENTS_OLDER_THAN = Duration.ofMinutes(5);

    private final Idempotency idempotency;
    private final IncompleteEventPublications incompleteEvents;

    PlatformJobs(Idempotency idempotency, IncompleteEventPublications incompleteEvents) {
        this.idempotency = idempotency;
        this.incompleteEvents = incompleteEvents;
    }

    /** Hourly: forgets idempotency answers older than 24 hours. */
    @Scheduled(cron = "${app.platform.jobs.idempotency-cleanup-cron}", zone = "UTC")
    @SchedulerLock(name = "platform.idempotency-cleanup", lockAtMostFor = "PT10M")
    public void deleteExpiredIdempotencyKeys() {
        int removed = idempotency.deleteExpired();
        if (removed > 0) {
            log.info("Removed {} expired idempotency keys", removed);
        }
    }

    /** Every 5 minutes: retries module events whose listener has not completed. */
    @Scheduled(cron = "${app.platform.jobs.event-resubmission-cron}", zone = "UTC")
    @SchedulerLock(name = "platform.event-resubmission", lockAtMostFor = "PT4M")
    public void resubmitIncompleteEvents() {
        incompleteEvents.resubmitIncompletePublicationsOlderThan(RESUBMIT_EVENTS_OLDER_THAN);
    }
}
