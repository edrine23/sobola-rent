package com.sobolarent.platform.support;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Declares a human-readable reference such as {@code PAY-2026-000001}. Each module declares the
 * specs it owns, and that module's migration creates the matching database sequence.
 */
public record SequenceSpec(String sequenceName, String prefix, int digitWidth) {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,62}");
    private static final Pattern PREFIX = Pattern.compile("[A-Z]{2,6}");

    public SequenceSpec {
        Objects.requireNonNull(sequenceName, "sequenceName");
        Objects.requireNonNull(prefix, "prefix");
        if (!NAME.matcher(sequenceName).matches()) {
            throw new IllegalArgumentException("Invalid sequence name: " + sequenceName);
        }
        if (!PREFIX.matcher(prefix).matches()) {
            throw new IllegalArgumentException("Prefix must be 2-6 upper-case letters: " + prefix);
        }
        if (digitWidth < 1 || digitWidth > 12) {
            throw new IllegalArgumentException("digitWidth must be between 1 and 12");
        }
    }
}
