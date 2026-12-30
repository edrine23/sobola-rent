package com.sobolarent.legal.config;

import com.sobolarent.legal.application.SendLegalChangeNotices;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tells every member about an announced material change, every minute on ONE server (ShedLock). The
 * test profile turns the cron off and tests call {@link SendLegalChangeNotices} directly.
 */
@Component
class LegalJobs {

    private final SendLegalChangeNotices sendLegalChangeNotices;

    LegalJobs(SendLegalChangeNotices sendLegalChangeNotices) {
        this.sendLegalChangeNotices = sendLegalChangeNotices;
    }

    @Scheduled(cron = "${app.legal.jobs.notice-cron:15 * * * * *}", zone = "UTC")
    @SchedulerLock(name = "legal.change-notices", lockAtMostFor = "PT10M", lockAtLeastFor = "PT10S")
    public void sendChangeNotices() {
        sendLegalChangeNotices.handle();
    }
}
