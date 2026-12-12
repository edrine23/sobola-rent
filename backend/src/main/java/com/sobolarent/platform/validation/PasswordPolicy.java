package com.sobolarent.platform.validation;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The password rules, as plain functions so registration, password change, reset and
 * staff-created accounts all share them.
 *
 * <p>They follow NIST SP 800-63B: length and "not a known-bad password" matter; composition rules
 * ("a capital, a digit, a symbol") do not, because people meet them predictably (Password1!).
 *
 * <ul>
 *   <li>at least 12 characters;
 *   <li>at most 72 bytes, bcrypt's limit (longer input would be silently cut);
 *   <li>at least 4 different characters (refuses {@code aaaaaaaaaaaa});
 *   <li>not on the blocklist, as typed or with digits and symbols removed, so {@code Kampala@2026}
 *       is caught by the listed word {@code kampala};
 *   <li>when the caller passes them, not containing the user's own name, email or phone.
 * </ul>
 *
 * <p>The blocklist is {@code security/common-passwords.txt}, one lower-case entry per line. It can
 * grow without code changes.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_BYTES = 72;
    public static final int MIN_DISTINCT_CHARACTERS = 4;
    static final int MIN_PERSONAL_DETAIL_LENGTH = 4;
    private static final String BLOCKLIST_RESOURCE = "/security/common-passwords.txt";
    private static final Set<String> BLOCKLIST = loadBlocklist();

    /** Each rule a password can break; the names are also message keys ({@code validation.password.*}). */
    public enum Violation {
        TOO_SHORT,
        TOO_LONG,
        TOO_FEW_DISTINCT_CHARACTERS,
        TOO_COMMON,
        CONTAINS_PERSONAL_DETAIL;

        public String messageKey() {
            return "validation.password." + name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    private PasswordPolicy() {}

    /** The rules the password breaks; empty when it is acceptable. */
    public static List<Violation> violations(String password) {
        return violations(password, List.of());
    }

    /**
     * @param personalDetails values the password must not contain (names, email, phone). Values
     *     shorter than 4 characters are ignored; for an email only the part before '@' counts.
     */
    public static List<Violation> violations(String password, Collection<String> personalDetails) {
        List<Violation> violations = new ArrayList<>();
        if (password.codePointCount(0, password.length()) < MIN_LENGTH) {
            violations.add(Violation.TOO_SHORT);
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            violations.add(Violation.TOO_LONG);
        }
        if (password.codePoints().distinct().count() < MIN_DISTINCT_CHARACTERS) {
            violations.add(Violation.TOO_FEW_DISTINCT_CHARACTERS);
        }
        if (isCommon(password)) {
            violations.add(Violation.TOO_COMMON);
        }
        if (containsPersonalDetail(password, personalDetails)) {
            violations.add(Violation.CONTAINS_PERSONAL_DETAIL);
        }
        return violations;
    }

    static boolean isCommon(String password) {
        String lower = password.toLowerCase(Locale.ROOT);
        String lettersOnly = lower.replaceAll("[^\\p{L}]", "");
        return BLOCKLIST.contains(lower) || (!lettersOnly.isEmpty() && BLOCKLIST.contains(lettersOnly));
    }

    static boolean containsPersonalDetail(String password, Collection<String> personalDetails) {
        if (personalDetails == null || personalDetails.isEmpty()) {
            return false;
        }
        String lower = password.toLowerCase(Locale.ROOT);
        for (String detail : personalDetails) {
            if (detail == null) {
                continue;
            }
            String value = detail.trim().toLowerCase(Locale.ROOT);
            int at = value.indexOf('@');
            if (at >= 0) {
                value = value.substring(0, at);
            }
            if (value.length() >= MIN_PERSONAL_DETAIL_LENGTH && lower.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> loadBlocklist() {
        InputStream stream = PasswordPolicy.class.getResourceAsStream(BLOCKLIST_RESOURCE);
        if (stream == null) {
            throw new IllegalStateException("Missing password blocklist " + BLOCKLIST_RESOURCE);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            return reader.lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .map(line -> line.toLowerCase(Locale.ROOT))
                    .collect(Collectors.toUnmodifiableSet());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
