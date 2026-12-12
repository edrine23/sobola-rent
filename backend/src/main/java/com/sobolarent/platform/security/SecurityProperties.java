package com.sobolarent.platform.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Security settings that differ per environment ({@code app.security.*}). Checked at start-up: a
 * short secret or an unknown active key stops the app instead of failing quietly later.
 *
 * @param userCacheTtl how long a user's snapshot is cached, which bounds how long a suspension or
 *     role change takes to apply (default 60 seconds, at most 5 minutes)
 */
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(Jwt jwt, Duration userCacheTtl) {

    public static final Duration DEFAULT_USER_CACHE_TTL = Duration.ofSeconds(60);

    public SecurityProperties {
        if (jwt == null) {
            throw new IllegalArgumentException("app.security.jwt must be configured");
        }
        userCacheTtl = userCacheTtl == null ? DEFAULT_USER_CACHE_TTL : userCacheTtl;
        if (userCacheTtl.isNegative() || userCacheTtl.isZero() || userCacheTtl.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("app.security.user-cache-ttl must be between 1s and 5m");
        }
    }

    /**
     * Access-token settings. {@code keys} lists every key that may still CHECK a token; {@code
     * activeKeyId} names the one that SIGNS new tokens. To rotate: add the new key, switch the active
     * id, and remove the old key once its last tokens have expired (one access-token lifetime).
     */
    public record Jwt(String issuer, Duration accessTokenTtl, String activeKeyId, List<SigningKey> keys) {

        public static final Duration DEFAULT_ACCESS_TOKEN_TTL = Duration.ofMinutes(15);

        public Jwt {
            if (issuer == null || issuer.isBlank()) {
                throw new IllegalArgumentException("app.security.jwt.issuer is required");
            }
            accessTokenTtl = accessTokenTtl == null ? DEFAULT_ACCESS_TOKEN_TTL : accessTokenTtl;
            if (accessTokenTtl.compareTo(Duration.ofMinutes(1)) < 0
                    || accessTokenTtl.compareTo(Duration.ofHours(1)) > 0) {
                throw new IllegalArgumentException("app.security.jwt.access-token-ttl must be between 1m and 1h");
            }
            if (keys == null || keys.isEmpty()) {
                throw new IllegalArgumentException("app.security.jwt.keys must list at least one signing key");
            }
            keys = List.copyOf(keys);
            Set<String> ids = new HashSet<>();
            for (SigningKey key : keys) {
                if (!ids.add(key.id())) {
                    throw new IllegalArgumentException("Duplicate JWT key id: " + key.id());
                }
            }
            if (activeKeyId == null || !ids.contains(activeKeyId)) {
                throw new IllegalArgumentException(
                        "app.security.jwt.active-key-id must name one of the configured keys " + ids);
            }
        }
    }

    /** An HMAC-SHA256 secret of at least 32 bytes (HS256 must not use a key shorter than its output). */
    public record SigningKey(String id, String secret) {

        public static final int MIN_SECRET_BYTES = 32;
        private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,32}");

        public SigningKey {
            if (id == null || !ID.matcher(id).matches()) {
                throw new IllegalArgumentException("JWT key id must be 1-32 letters, digits, '_' or '-': " + id);
            }
            if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
                throw new IllegalArgumentException("JWT key '" + id + "' needs a secret of at least " + MIN_SECRET_BYTES
                        + " bytes (generate one with: openssl rand -base64 48)");
            }
        }

        byte[] secretBytes() {
            return secret.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public String toString() {
            return "SigningKey[id=" + id + ", secret=***]"; // never print the secret
        }
    }
}
