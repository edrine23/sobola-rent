package com.sobolarent.platform.validation;

import java.util.regex.Pattern;

/**
 * Ugandan mobile numbers, in one place for validation and for code that stores numbers.
 *
 * <p>Accepted: {@code +2567XXXXXXXX} or {@code 07XXXXXXXX}; spaces and hyphens are ignored, so
 * {@code 0772 123 456} is fine. Only mobile numbers (the 7x ranges), because every number must be
 * able to receive SMS. The old system also accepted 039 numbers, which are fixed lines; that was
 * dropped. Foreign numbers are a later decision (see plan.md, 2026-12-12).
 */
public final class PhoneNumbers {

    private static final Pattern UGANDA_MOBILE = Pattern.compile("^(\\+256|0)7[0-9]{8}$");

    private PhoneNumbers() {}

    public static boolean isValidUganda(String value) {
        return value != null && UGANDA_MOBILE.matcher(strip(value)).matches();
    }

    /** The {@code +256} form. Store and compare numbers in this form only. */
    public static String normalizeUganda(String value) {
        if (!isValidUganda(value)) {
            throw new IllegalArgumentException("Not a valid Ugandan mobile number");
        }
        String stripped = strip(value);
        return stripped.startsWith("0") ? "+256" + stripped.substring(1) : stripped;
    }

    private static String strip(String value) {
        return value.trim().replaceAll("[\\s-]", "");
    }
}
