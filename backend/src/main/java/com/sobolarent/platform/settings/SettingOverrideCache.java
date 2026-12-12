package com.sobolarent.platform.settings;

import java.util.Optional;
import java.util.function.Function;

/**
 * A short-lived cache of admin overrides, so reading a setting does not hit the database on every
 * request.
 *
 * <p>Today: {@link CaffeineSettingOverrideCache}, in this server's memory. When the app runs on
 * more than one server, an eviction on one server does not reach the others; they see the change
 * only when their entry expires (60 seconds). A shared implementation (Redis) can replace this
 * interface without touching {@link Settings} or its callers.
 */
interface SettingOverrideCache {

    /** The cached override for the key, loading (and caching) it on a miss. Empty: no override. */
    Optional<String> get(String key, Function<String, Optional<String>> loader);

    void evict(String key);
}
