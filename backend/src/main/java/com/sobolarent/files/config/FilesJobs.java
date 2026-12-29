package com.sobolarent.files.config;

import com.sobolarent.files.application.MaintainFiles;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the store and the table in step, every 10 minutes on ONE server (ShedLock). The test
 * profile turns the cron off and tests call {@link MaintainFiles} directly.
 */
@Component
class FilesJobs {

    private final MaintainFiles maintainFiles;

    FilesJobs(MaintainFiles maintainFiles) {
        this.maintainFiles = maintainFiles;
    }

    @Scheduled(cron = "${app.files.jobs.maintenance-cron:0 */10 * * * *}", zone = "UTC")
    @SchedulerLock(name = "files.maintenance", lockAtMostFor = "PT9M", lockAtLeastFor = "PT30S")
    public void maintain() {
        maintainFiles.handle();
    }
}
