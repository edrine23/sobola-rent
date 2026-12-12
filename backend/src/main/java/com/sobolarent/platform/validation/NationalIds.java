package com.sobolarent.platform.validation;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Uganda National Identification Number (NIN) rules, in one place.
 *
 * <p>PROVISIONAL: a NIN is taken to be 14 letters and digits, the first two being letters (for
 * example {@code CM12345678ABCD}). The finer structure has not been checked against NIRA's
 * specification. Tighten the pattern here once it is confirmed; nothing else needs to change.
 */
public final class NationalIds {

    private static final Pattern NIN = Pattern.compile("^[A-Z]{2}[A-Z0-9]{12}$");

    private NationalIds() {}

    /** Ignores case and surrounding spaces. */
    public static boolean isValidNin(String value) {
        return value != null && NIN.matcher(normalizeNin(value)).matches();
    }

    /** The form used for storage and hashing: trimmed, upper case. */
    public static String normalizeNin(String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
