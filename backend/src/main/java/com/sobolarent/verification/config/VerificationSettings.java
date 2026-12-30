package com.sobolarent.verification.config;

import com.sobolarent.platform.settings.SettingDefinition;
import com.sobolarent.verification.application.IdentityChecker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Runtime limits of identity verification, and the default checker (manual review only). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(VerificationProperties.class)
public class VerificationSettings {

    public static final SettingDefinition<Integer> SUBMISSIONS_PER_30_DAYS = SettingDefinition.integer(
            "VERIFICATION_SUBMISSIONS_PER_30_DAYS",
            5,
            1,
            50,
            "Identity verification submissions one member may make in 30 days");
    public static final SettingDefinition<Integer> CLAIM_MINUTES = SettingDefinition.integer(
            "VERIFICATION_CLAIM_MINUTES",
            30,
            5,
            480,
            "How long an officer holds a claimed identity verification before it returns to the queue");
    public static final SettingDefinition<Integer> REJECTED_FILES_RETENTION_DAYS = SettingDefinition.integer(
            "VERIFICATION_REJECTED_FILES_RETENTION_DAYS",
            90,
            7,
            3650,
            "Days the ID photos of a rejected identity verification are kept");
    public static final SettingDefinition<Integer> REVOKED_FILES_RETENTION_DAYS = SettingDefinition.integer(
            "VERIFICATION_REVOKED_FILES_RETENTION_DAYS",
            730,
            30,
            3650,
            "Days the ID photos of a revoked identity verification are kept (evidence)");
    public static final SettingDefinition<Integer> CHECK_MAX_ATTEMPTS = SettingDefinition.integer(
            "VERIFICATION_CHECK_MAX_ATTEMPTS",
            10,
            1,
            100,
            "Times the background job asks the automated checker about one submission before giving up (ERROR)");

    @Bean
    SettingDefinition<Integer> verificationSubmissionsPer30Days() {
        return SUBMISSIONS_PER_30_DAYS;
    }

    @Bean
    SettingDefinition<Integer> verificationClaimMinutes() {
        return CLAIM_MINUTES;
    }

    @Bean
    SettingDefinition<Integer> verificationRejectedFilesRetentionDays() {
        return REJECTED_FILES_RETENTION_DAYS;
    }

    @Bean
    SettingDefinition<Integer> verificationRevokedFilesRetentionDays() {
        return REVOKED_FILES_RETENTION_DAYS;
    }

    @Bean
    SettingDefinition<Integer> verificationCheckMaxAttempts() {
        return CHECK_MAX_ATTEMPTS;
    }

    /** No automated check until a provider adapter is added (ADR 0004): the officer reviews by eye. */
    @Bean
    @ConditionalOnMissingBean(IdentityChecker.class)
    IdentityChecker identityChecker() {
        return new IdentityChecker.ManualReviewOnly();
    }
}
