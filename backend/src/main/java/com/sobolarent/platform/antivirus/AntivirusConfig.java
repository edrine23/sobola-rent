package com.sobolarent.platform.antivirus;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** Picks the scanner from {@code app.antivirus.provider}: CLAMAV, or DEV (refused in prod). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AntivirusConfig.AntivirusProperties.class)
class AntivirusConfig {

    enum Provider {
        DEV,
        CLAMAV
    }

    @ConfigurationProperties(prefix = "app.antivirus")
    record AntivirusProperties(Provider provider, String host, Integer port, Duration timeout) {

        AntivirusProperties {
            provider = provider == null ? Provider.DEV : provider;
            host = host == null || host.isBlank() ? "localhost" : host;
            port = port == null ? 3310 : port;
            timeout = timeout == null ? Duration.ofSeconds(20) : timeout;
        }
    }

    /** One shared instance, so tests can switch it off. */
    @Bean
    DevMalwareScanner devMalwareScanner() {
        return new DevMalwareScanner();
    }

    /** In DEV mode a view of the dev scanner, so the test hook reaches what uploads use. */
    @Bean
    MalwareScanner malwareScanner(AntivirusProperties properties, Environment environment, DevMalwareScanner dev) {
        return switch (properties.provider()) {
            case DEV -> {
                if (environment.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException("app.antivirus.provider=DEV must never run in production. "
                            + "Run the clamav container and set ANTIVIRUS_PROVIDER=CLAMAV.");
                }
                yield dev::scan;
            }
            case CLAMAV -> new ClamAvScanner(properties.host(), properties.port(), properties.timeout());
        };
    }
}
