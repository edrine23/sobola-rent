package com.sobolarent.platform.scheduling;

import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Scheduled jobs. Every job adds {@code @SchedulerLock(name = ..., lockAtMostFor = ...)} so it runs
 * on one server at a time; ShedLock keeps the lock in the {@code shedlock} table. Lock times use
 * the database clock, so servers whose clocks drift still agree on who holds a lock.
 *
 * <p>{@code lockAtMostFor} is the safety net if the server holding the lock dies: longer than the
 * job ever takes, shorter than its interval.
 *
 * <p>Each job's cron is a property; the test profile sets it to {@code -} (off), and tests call the
 * job method directly.
 *
 * <p>{@code @Async} methods (such as the notification attempt right after commit) run on Spring
 * Boot's {@code applicationTaskExecutor}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableAsync
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
class SchedulingConfig {

    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
    }
}
