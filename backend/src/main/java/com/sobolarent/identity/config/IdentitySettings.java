package com.sobolarent.identity.config;

import com.sobolarent.platform.settings.SettingDefinition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The identity module's runtime settings: admins can change them while the app runs. Session
 * lifetimes are shorter for staff, who can see personal data and act on other accounts.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityProperties.class)
public class IdentitySettings {

    public static final SettingDefinition<Integer> MEMBER_SESSION_IDLE_DAYS = SettingDefinition.integer(
            "IDENTITY_MEMBER_SESSION_IDLE_DAYS", 7, 1, 30, "A member is signed out after this many days unused");

    public static final SettingDefinition<Integer> MEMBER_SESSION_MAX_DAYS = SettingDefinition.integer(
            "IDENTITY_MEMBER_SESSION_MAX_DAYS", 30, 1, 90, "A member must sign in again after this many days");

    public static final SettingDefinition<Integer> STAFF_SESSION_IDLE_HOURS = SettingDefinition.integer(
            "IDENTITY_STAFF_SESSION_IDLE_HOURS", 12, 1, 72, "Staff are signed out after this many hours unused");

    public static final SettingDefinition<Integer> STAFF_SESSION_MAX_DAYS = SettingDefinition.integer(
            "IDENTITY_STAFF_SESSION_MAX_DAYS", 7, 1, 30, "Staff must sign in again after this many days");

    @Bean
    SettingDefinition<Integer> identityMemberSessionIdleDays() {
        return MEMBER_SESSION_IDLE_DAYS;
    }

    @Bean
    SettingDefinition<Integer> identityMemberSessionMaxDays() {
        return MEMBER_SESSION_MAX_DAYS;
    }

    @Bean
    SettingDefinition<Integer> identityStaffSessionIdleHours() {
        return STAFF_SESSION_IDLE_HOURS;
    }

    @Bean
    SettingDefinition<Integer> identityStaffSessionMaxDays() {
        return STAFF_SESSION_MAX_DAYS;
    }
}
