package com.sobolarent.verification.config;

import com.sobolarent.verification.application.RunIdentityChecks;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Asks the automated checker about waiting submissions, every minute on ONE server (ShedLock). With
 * the default manual-only checker nothing is ever waiting. The test profile turns the cron off and
 * tests call {@link RunIdentityChecks} directly.
 */
@Component
class VerificationJobs {

    private final RunIdentityChecks runIdentityChecks;

    VerificationJobs(RunIdentityChecks runIdentityChecks) {
        this.runIdentityChecks = runIdentityChecks;
    }

    @Scheduled(cron = "${app.verification.jobs.check-cron:0 * * * * *}", zone = "UTC")
    @SchedulerLock(name = "verification.checks", lockAtMostFor = "PT5M", lockAtLeastFor = "PT10S")
    public void runChecks() {
        runIdentityChecks.handle();
    }
}
