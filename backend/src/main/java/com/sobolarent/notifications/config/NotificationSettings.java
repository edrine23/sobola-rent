package com.sobolarent.notifications.config;

import com.sobolarent.platform.settings.SettingDefinition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Runtime-tunable notification limits: an admin override applies within a minute, no deploy. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NotificationProperties.class)
public class NotificationSettings {

    /**
     * The most SMS the whole platform sends per Kampala day before NORMAL ones wait until tomorrow.
     * Codes and security alerts (CRITICAL) are never held back, but they do count. It bounds the cost
     * of SMS pumping, where bots trigger texts to premium numbers.
     */
    public static final SettingDefinition<Integer> SMS_DAILY_CAP = SettingDefinition.integer(
            "NOTIFICATIONS_SMS_DAILY_CAP",
            2000,
            1,
            1_000_000,
            "SMS the platform sends per day before non-critical SMS wait until tomorrow (codes always go)");

    @Bean
    SettingDefinition<Integer> notificationsSmsDailyCap() {
        return SMS_DAILY_CAP;
    }
}
