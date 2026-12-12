package com.sobolarent.platform.ratelimit;

import com.sobolarent.platform.settings.SettingDefinition;
import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * A per-client-IP limit on one endpoint. Modules declare their own policies as beans, so the
 * platform never needs to know about a module:
 *
 * <pre>
 * &#64;Bean
 * RateLimitPolicy loginRateLimit(SettingDefinition&lt;Integer&gt; loginPerIpPerMinute) {
 *     return new RateLimitPolicy("login", HttpMethod.POST, "/api/v1/auth/login",
 *             loginPerIpPerMinute, Duration.ofMinutes(1));
 * }
 * </pre>
 *
 * The limit is a runtime setting, so admins can tune it without a release. Keep per-IP limits
 * generous: mobile networks put many people behind one address. Accounts are protected mainly by
 * per-account limits (login lockout), which the identity module adds.
 */
public record RateLimitPolicy(
        String name, HttpMethod method, String pattern, SettingDefinition<Integer> limit, Duration period) {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]{1,40}");

    public RateLimitPolicy {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(limit, "limit");
        Objects.requireNonNull(period, "period");
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Rate limit policy name must be lower-case-with-hyphens: " + name);
        }
        PathPatternParser.defaultInstance.parse(Objects.requireNonNull(pattern, "pattern"));
        if (period.isNegative() || period.isZero()) {
            throw new IllegalArgumentException("Rate limit period must be positive");
        }
    }

    PathPattern parsedPattern() {
        return PathPatternParser.defaultInstance.parse(pattern);
    }
}
