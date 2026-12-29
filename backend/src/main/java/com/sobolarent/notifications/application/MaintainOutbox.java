package com.sobolarent.notifications.application;

import com.sobolarent.notifications.config.NotificationProperties;
import com.sobolarent.notifications.persistence.OutboxStore;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Housekeeping: expires messages that can no longer be delivered in time (their content is wiped),
 * and deletes delivery history older than the retention period (90 days).
 */
@Slf4j
@Component
public class MaintainOutbox {

    private final OutboxStore store;
    private final NotificationProperties properties;
    private final BusinessClock clock;

    MaintainOutbox(OutboxStore store, NotificationProperties properties, BusinessClock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void handle() {
        Instant now = clock.now();
        int expired = store.expireOverdue(now);
        int deleted = store.deleteFinishedBefore(now.minus(properties.retention()));
        if (expired > 0 || deleted > 0) {
            log.info("Outbox maintenance: {} expired, {} old rows deleted", expired, deleted);
        }
    }
}
