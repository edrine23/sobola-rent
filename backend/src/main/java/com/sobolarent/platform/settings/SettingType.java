package com.sobolarent.platform.settings;

/**
 * How a setting's value is read from storage, written back, and checked. The text form is what
 * the database stores and what admins see.
 */
public sealed interface SettingType<T> {

    /** Short name shown to admins: {@code INTEGER}, {@code BOOLEAN} or {@code TEXT}. */
    String label();

    /** @throws IllegalArgumentException with an admin-readable reason when the text is not valid */
    T parse(String raw);

    String format(T value);

    /** @throws IllegalArgumentException with an admin-readable reason when the value is not allowed */
    void validate(T value);

    /** A whole number between {@code min} and {@code max}, inclusive. */
    record IntegerRange(int min, int max) implements SettingType<Integer> {

        public IntegerRange {
            if (min > max) {
                throw new IllegalArgumentException("min must not exceed max");
            }
        }

        @Override
        public String label() {
            return "INTEGER";
        }

        @Override
        public Integer parse(String raw) {
            if (raw == null) {
                throw new IllegalArgumentException("a value is required");
            }
            int value;
            try {
                value = Integer.parseInt(raw.trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("must be a whole number");
            }
            validate(value);
            return value;
        }

        @Override
        public String format(Integer value) {
            return Integer.toString(value);
        }

        @Override
        public void validate(Integer value) {
            if (value == null) {
                throw new IllegalArgumentException("a value is required");
            }
            if (value < min || value > max) {
                throw new IllegalArgumentException("must be between " + min + " and " + max);
            }
        }
    }

    /** {@code true} or {@code false}. */
    record Flag() implements SettingType<Boolean> {

        @Override
        public String label() {
            return "BOOLEAN";
        }

        @Override
        public Boolean parse(String raw) {
            if (raw != null) {
                String value = raw.trim();
                if (value.equalsIgnoreCase("true")) {
                    return Boolean.TRUE;
                }
                if (value.equalsIgnoreCase("false")) {
                    return Boolean.FALSE;
                }
            }
            throw new IllegalArgumentException("must be 'true' or 'false'");
        }

        @Override
        public String format(Boolean value) {
            return value.toString();
        }

        @Override
        public void validate(Boolean value) {
            if (value == null) {
                throw new IllegalArgumentException("a value is required");
            }
        }
    }

    /** Free text of at most {@code maxLength} characters. */
    record Text(int maxLength) implements SettingType<String> {

        public Text {
            if (maxLength < 1) {
                throw new IllegalArgumentException("maxLength must be positive");
            }
        }

        @Override
        public String label() {
            return "TEXT";
        }

        @Override
        public String parse(String raw) {
            validate(raw);
            return raw;
        }

        @Override
        public String format(String value) {
            return value;
        }

        @Override
        public void validate(String value) {
            if (value == null) {
                throw new IllegalArgumentException("a value is required");
            }
            if (value.length() > maxLength) {
                throw new IllegalArgumentException("must be at most " + maxLength + " characters");
            }
        }
    }
}
