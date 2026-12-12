package com.sobolarent.platform.audit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Makes audit details safe to store:
 *
 * <ul>
 *   <li>values under sensitive-looking keys (password, token, secret, NIN, ...) become {@code
 *       [REDACTED]};
 *   <li>long strings are cut at 500 characters;
 *   <li>nesting deeper than 4 levels becomes {@code [TRUNCATED]}.
 * </ul>
 *
 * <p>This is a safety net, not permission to pass secrets: callers should not put them in details
 * at all, and should mask personal data with {@code platform.support.Masking}.
 */
public final class AuditDetails {

    static final String REDACTED = "[REDACTED]";
    static final String TRUNCATED = "[TRUNCATED]";
    private static final int MAX_STRING_LENGTH = 500;
    private static final int MAX_DEPTH = 4;
    private static final List<String> SENSITIVE_FRAGMENTS =
            List.of("password", "passwd", "secret", "token", "authorization", "apikey", "credential");
    private static final List<String> SENSITIVE_SUFFIXES = List.of("nin", "nationalid", "nationalidentitynumber");

    private AuditDetails() {}

    public static Map<String, Object> sanitize(Map<String, ?> details) {
        return sanitizeMap(details, 0);
    }

    static boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return SENSITIVE_FRAGMENTS.stream().anyMatch(normalized::contains)
                || SENSITIVE_SUFFIXES.stream().anyMatch(normalized::endsWith);
    }

    private static Map<String, Object> sanitizeMap(Map<?, ?> source, int depth) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            String key = String.valueOf(entry.getKey());
            result.put(key, isSensitiveKey(key) ? REDACTED : sanitizeValue(entry.getValue(), depth + 1));
        }
        return result;
    }

    private static Object sanitizeValue(Object value, int depth) {
        if (value == null || value instanceof Number || value instanceof Boolean || value instanceof Enum<?>) {
            return value;
        }
        if (depth > MAX_DEPTH) {
            return TRUNCATED;
        }
        if (value instanceof Map<?, ?> map) {
            return sanitizeMap(map, depth);
        }
        if (value instanceof Collection<?> collection) {
            List<Object> items = new ArrayList<>(collection.size());
            for (Object item : collection) {
                items.add(sanitizeValue(item, depth + 1));
            }
            return items;
        }
        String text = String.valueOf(value);
        return text.length() > MAX_STRING_LENGTH ? text.substring(0, MAX_STRING_LENGTH) + "..." : text;
    }
}
