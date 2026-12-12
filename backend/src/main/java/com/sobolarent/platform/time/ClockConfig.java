package com.sobolarent.platform.time;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The application's clocks. Tests replace the {@link Clock} bean with a {@code MutableClock} (in
 * the test sources) to move time forward.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TimeProperties.class)
class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    BusinessClock businessClock(Clock clock, TimeProperties properties) {
        return new BusinessClock(clock, properties.businessZone());
    }
}
