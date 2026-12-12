package com.sobolarent.platform.settings;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/** {@link SettingOverrideCache} in this server's memory. Entries expire 60 seconds after loading. */
@Component
class CaffeineSettingOverrideCache implements SettingOverrideCache {

    static final Duration TIME_TO_LIVE = Duration.ofSeconds(60);

    private final Cache<String, Optional<String>> cache = Caffeine.newBuilder()
            .maximumSize(1_000)
            .expireAfterWrite(TIME_TO_LIVE)
            .build();

    @Override
    public Optional<String> get(String key, Function<String, Optional<String>> loader) {
        return cache.get(key, loader);
    }

    @Override
    public void evict(String key) {
        cache.invalidate(key);
    }
}
