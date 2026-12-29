package com.sobolarent.platform.storage;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

/** Builds the configured {@link ObjectStore}. LOCAL is refused in the prod profile. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(StorageProperties.class)
class StorageConfig {

    @Bean(destroyMethod = "")
    ObjectStore objectStore(StorageProperties properties, Environment environment) {
        return switch (properties.store()) {
            case LOCAL -> {
                if (environment.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException("app.storage.store=LOCAL must never run in production: the "
                            + "server disk is not backed up. Set STORAGE_STORE=S3 and S3_BUCKET.");
                }
                yield new LocalObjectStore(Path.of(properties.local().root()));
            }
            case S3 ->
                new S3ObjectStore(s3Client(properties.s3()), properties.s3().bucket());
        };
    }

    static S3Client s3Client(StorageProperties.S3 settings) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(settings.region()))
                .httpClientBuilder(ApacheHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(5))
                        .socketTimeout(Duration.ofSeconds(30)))
                .forcePathStyle(settings.pathStyle());
        if (settings.endpoint() != null) {
            builder.endpointOverride(URI.create(settings.endpoint()));
        }
        builder.credentialsProvider(
                settings.accessKeyId() != null
                        ? StaticCredentialsProvider.create(
                                AwsBasicCredentials.create(settings.accessKeyId(), settings.secretAccessKey()))
                        : DefaultCredentialsProvider.builder().build());
        return builder.build();
    }
}
