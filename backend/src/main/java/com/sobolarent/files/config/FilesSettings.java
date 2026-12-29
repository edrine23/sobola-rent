package com.sobolarent.files.config;

import com.sobolarent.platform.ratelimit.RateLimitPolicy;
import com.sobolarent.platform.settings.SettingDefinition;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

/** Upload limits (runtime settings) and the per-address upload rate limit. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FilesProperties.class)
public class FilesSettings {

    public static final SettingDefinition<Integer> UPLOADS_PER_USER_PER_HOUR = SettingDefinition.integer(
            "FILES_UPLOADS_PER_USER_PER_HOUR", 30, 1, 1_000, "Files one person may upload per hour");
    public static final SettingDefinition<Integer> STORAGE_MB_PER_USER = SettingDefinition.integer(
            "FILES_STORAGE_MB_PER_USER", 200, 10, 100_000, "Storage one person's live files may use, in MB");
    public static final SettingDefinition<Integer> UPLOADS_PER_IP_PER_HOUR = SettingDefinition.integer(
            "FILES_UPLOADS_PER_IP_PER_HOUR", 60, 1, 10_000, "File uploads one IP address may make per hour");

    @Bean
    SettingDefinition<Integer> filesUploadsPerUserPerHour() {
        return UPLOADS_PER_USER_PER_HOUR;
    }

    @Bean
    SettingDefinition<Integer> filesStorageMbPerUser() {
        return STORAGE_MB_PER_USER;
    }

    @Bean
    SettingDefinition<Integer> filesUploadsPerIpPerHour() {
        return UPLOADS_PER_IP_PER_HOUR;
    }

    @Bean
    RateLimitPolicy fileUploadRateLimit() {
        return new RateLimitPolicy(
                "file-upload", HttpMethod.POST, "/api/v1/files", UPLOADS_PER_IP_PER_HOUR, Duration.ofHours(1));
    }
}
