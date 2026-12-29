package com.sobolarent.identity.config;

import com.sobolarent.platform.ratelimit.RateLimitPolicy;
import com.sobolarent.platform.settings.SettingDefinition;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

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

    public static final SettingDefinition<Integer> MAX_SESSIONS_PER_USER = SettingDefinition.integer(
            "IDENTITY_MAX_SESSIONS_PER_USER",
            10,
            1,
            50,
            "Signed-in devices per account; the least recently used is signed out");

    // ----- wrong passwords, per typed email/phone (the real account protection) -----

    public static final SettingDefinition<Integer> LOGIN_MAX_FAILED_ATTEMPTS = SettingDefinition.integer(
            "IDENTITY_LOGIN_MAX_FAILED_ATTEMPTS",
            5,
            3,
            20,
            "Wrong passwords within 15 minutes before sign-in is locked");

    public static final SettingDefinition<Integer> LOGIN_LOCK_MINUTES = SettingDefinition.integer(
            "IDENTITY_LOGIN_LOCK_MINUTES", 15, 1, 240, "First lockout in minutes; each lockout in a row doubles it");

    public static final SettingDefinition<Integer> LOGIN_LOCK_MAX_MINUTES = SettingDefinition.integer(
            "IDENTITY_LOGIN_LOCK_MAX_MINUTES",
            60,
            1,
            1440,
            "Longest lockout in minutes (lockouts are never permanent)");

    // ----- per client IP address (generous: mobile networks share addresses) -----

    public static final SettingDefinition<Integer> LOGIN_PER_IP_PER_MINUTE = SettingDefinition.integer(
            "IDENTITY_LOGIN_PER_IP_PER_MINUTE", 30, 1, 10_000, "Sign-in requests one IP address may make per minute");

    public static final SettingDefinition<Integer> REGISTER_PER_IP_PER_HOUR = SettingDefinition.integer(
            "IDENTITY_REGISTER_PER_IP_PER_HOUR", 30, 1, 10_000, "Sign-ups one IP address may make per hour");

    public static final SettingDefinition<Integer> REFRESH_PER_IP_PER_MINUTE = SettingDefinition.integer(
            "IDENTITY_REFRESH_PER_IP_PER_MINUTE", 120, 1, 10_000, "Token refreshes one IP address may make per minute");

    // ----- one-time codes (per account, and per phone number for SMS) -----

    public static final SettingDefinition<Integer> CODE_RESEND_COOLDOWN_SECONDS = SettingDefinition.integer(
            "IDENTITY_CODE_RESEND_COOLDOWN_SECONDS",
            60,
            10,
            3600,
            "Seconds before another code for the same purpose can be sent");

    public static final SettingDefinition<Integer> CODE_MAX_SENDS_PER_HOUR = SettingDefinition.integer(
            "IDENTITY_CODE_MAX_SENDS_PER_HOUR", 5, 1, 50, "Codes per account and purpose per hour");

    public static final SettingDefinition<Integer> CODE_MAX_SMS_PER_NUMBER_PER_DAY = SettingDefinition.integer(
            "IDENTITY_CODE_MAX_SMS_PER_NUMBER_PER_DAY",
            10,
            1,
            100,
            "Code SMS one phone number may receive per day, across accounts and purposes");

    public static final SettingDefinition<Integer> PASSWORD_FORGOT_PER_IP_PER_HOUR = SettingDefinition.integer(
            "IDENTITY_PASSWORD_FORGOT_PER_IP_PER_HOUR",
            10,
            1,
            10_000,
            "Forgot-password requests one IP address may make per hour");

    public static final SettingDefinition<Integer> PASSWORD_RESET_PER_IP_PER_HOUR = SettingDefinition.integer(
            "IDENTITY_PASSWORD_RESET_PER_IP_PER_HOUR",
            30,
            1,
            10_000,
            "Password-reset attempts one IP address may make per hour");

    public static final SettingDefinition<Integer> INVITATION_ACCEPT_PER_IP_PER_HOUR = SettingDefinition.integer(
            "IDENTITY_INVITATION_ACCEPT_PER_IP_PER_HOUR",
            30,
            1,
            10_000,
            "Staff-invitation accept attempts one IP address may make per hour");

    @Bean
    SettingDefinition<Integer> identityInvitationAcceptPerIpPerHour() {
        return INVITATION_ACCEPT_PER_IP_PER_HOUR;
    }

    @Bean
    RateLimitPolicy invitationAcceptRateLimit() {
        return new RateLimitPolicy(
                "staff-invitation-accept",
                HttpMethod.POST,
                "/api/v1/auth/staff-invitation/accept",
                INVITATION_ACCEPT_PER_IP_PER_HOUR,
                Duration.ofHours(1));
    }

    @Bean
    SettingDefinition<Integer> identityCodeResendCooldownSeconds() {
        return CODE_RESEND_COOLDOWN_SECONDS;
    }

    @Bean
    SettingDefinition<Integer> identityCodeMaxSendsPerHour() {
        return CODE_MAX_SENDS_PER_HOUR;
    }

    @Bean
    SettingDefinition<Integer> identityCodeMaxSmsPerNumberPerDay() {
        return CODE_MAX_SMS_PER_NUMBER_PER_DAY;
    }

    @Bean
    SettingDefinition<Integer> identityPasswordForgotPerIpPerHour() {
        return PASSWORD_FORGOT_PER_IP_PER_HOUR;
    }

    @Bean
    SettingDefinition<Integer> identityPasswordResetPerIpPerHour() {
        return PASSWORD_RESET_PER_IP_PER_HOUR;
    }

    @Bean
    RateLimitPolicy passwordForgotRateLimit() {
        return new RateLimitPolicy(
                "password-forgot",
                HttpMethod.POST,
                "/api/v1/auth/password/forgot",
                PASSWORD_FORGOT_PER_IP_PER_HOUR,
                Duration.ofHours(1));
    }

    @Bean
    RateLimitPolicy passwordResetRateLimit() {
        return new RateLimitPolicy(
                "password-reset",
                HttpMethod.POST,
                "/api/v1/auth/password/reset",
                PASSWORD_RESET_PER_IP_PER_HOUR,
                Duration.ofHours(1));
    }

    @Bean
    SettingDefinition<Integer> identityMaxSessionsPerUser() {
        return MAX_SESSIONS_PER_USER;
    }

    @Bean
    SettingDefinition<Integer> identityLoginMaxFailedAttempts() {
        return LOGIN_MAX_FAILED_ATTEMPTS;
    }

    @Bean
    SettingDefinition<Integer> identityLoginLockMinutes() {
        return LOGIN_LOCK_MINUTES;
    }

    @Bean
    SettingDefinition<Integer> identityLoginLockMaxMinutes() {
        return LOGIN_LOCK_MAX_MINUTES;
    }

    @Bean
    SettingDefinition<Integer> identityLoginPerIpPerMinute() {
        return LOGIN_PER_IP_PER_MINUTE;
    }

    @Bean
    SettingDefinition<Integer> identityRegisterPerIpPerHour() {
        return REGISTER_PER_IP_PER_HOUR;
    }

    @Bean
    SettingDefinition<Integer> identityRefreshPerIpPerMinute() {
        return REFRESH_PER_IP_PER_MINUTE;
    }

    @Bean
    RateLimitPolicy loginRateLimit() {
        return new RateLimitPolicy(
                "login", HttpMethod.POST, "/api/v1/auth/login", LOGIN_PER_IP_PER_MINUTE, Duration.ofMinutes(1));
    }

    @Bean
    RateLimitPolicy registerRateLimit() {
        return new RateLimitPolicy(
                "register", HttpMethod.POST, "/api/v1/auth/register", REGISTER_PER_IP_PER_HOUR, Duration.ofHours(1));
    }

    @Bean
    RateLimitPolicy refreshRateLimit() {
        return new RateLimitPolicy(
                "refresh", HttpMethod.POST, "/api/v1/auth/refresh", REFRESH_PER_IP_PER_MINUTE, Duration.ofMinutes(1));
    }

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
