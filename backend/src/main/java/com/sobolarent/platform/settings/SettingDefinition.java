package com.sobolarent.platform.settings;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One limit or switch that admins can change while the app runs. The default lives here, in code,
 * so adding a setting needs no migration; the database stores only admin overrides.
 *
 * <p>A module declares its settings as beans, usually in its {@code config/} package:
 *
 * <pre>
 * &#64;Bean
 * SettingDefinition&lt;Integer&gt; loginMaxFailedAttempts() {
 *     return SettingDefinition.integer("LOGIN_MAX_FAILED_ATTEMPTS", 5, 3, 20,
 *             "Failed sign-ins before an account is locked");
 * }
 * </pre>
 *
 * and reads them with {@link Settings#get(SettingDefinition)}. Secrets and deployment values (URLs,
 * keys, bucket names) do not belong here: they are environment configuration.
 */
public record SettingDefinition<T>(String key, SettingType<T> type, T defaultValue, String description) {

    private static final Pattern KEY = Pattern.compile("[A-Z][A-Z0-9_]{2,99}");

    public SettingDefinition {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Setting key must be UPPER_SNAKE_CASE (3-100 characters): " + key);
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Setting " + key + " needs a description");
        }
        try {
            type.validate(defaultValue);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Default for setting " + key + " is invalid: " + ex.getMessage(), ex);
        }
    }

    public T parse(String raw) {
        return type.parse(raw);
    }

    public String format(T value) {
        return type.format(value);
    }

    String defaultAsText() {
        return format(defaultValue);
    }

    public static SettingDefinition<Integer> integer(
            String key, int defaultValue, int min, int max, String description) {
        return new SettingDefinition<>(key, new SettingType.IntegerRange(min, max), defaultValue, description);
    }

    public static SettingDefinition<Boolean> bool(String key, boolean defaultValue, String description) {
        return new SettingDefinition<>(key, new SettingType.Flag(), defaultValue, description);
    }

    public static SettingDefinition<String> text(String key, String defaultValue, int maxLength, String description) {
        return new SettingDefinition<>(key, new SettingType.Text(maxLength), defaultValue, description);
    }
}
