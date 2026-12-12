package com.sobolarent.identity.domain;

import java.util.Optional;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * The public identifier every member gets at sign-up, for example {@code SBL-7K3M-9QX2}. People read
 * it aloud and type it, so:
 *
 * <ul>
 *   <li><b>Random, not sequential</b>: seven random characters (32^7, about 34 billion values), so
 *       nobody can walk the id space to discover members.
 *   <li><b>Crockford base32</b>: digits and capitals without I, L, O and U, so no two characters
 *       look alike. When typed, O is read as 0 and I or L as 1.
 *   <li><b>A check character</b> (Luhn mod 32) as the eighth: any single mistyped character is
 *       caught before a lookup is even attempted.
 * </ul>
 */
public final class SobolaId {

    public static final String PREFIX = "SBL";
    static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int BASE = ALPHABET.length();
    private static final int RANDOM_LENGTH = 7;
    private static final Pattern CANONICAL = Pattern.compile("SBL-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");

    private SobolaId() {}

    /** A new, well-formed id. Uniqueness is the caller's job (the database has a unique index). */
    public static String generate(RandomGenerator random) {
        StringBuilder body = new StringBuilder(RANDOM_LENGTH + 1);
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            body.append(ALPHABET.charAt(random.nextInt(BASE)));
        }
        body.append(checkCharacter(body));
        return format(body);
    }

    /** True only for the exact stored form with a correct check character. */
    public static boolean isValid(String value) {
        return value != null
                && CANONICAL.matcher(value).matches()
                && checksumHolds(value.substring(4, 8) + value.substring(9));
    }

    /**
     * Turns what a person typed ({@code "sbl 7k3m 9qx2"}, {@code "7K3M-9QX2"}, an O for a 0) into
     * the stored form, or empty when it cannot be a Sobola ID.
     */
    public static Optional<String> normalize(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String compact = input.toUpperCase(java.util.Locale.ROOT).replaceAll("[\\s-]", "");
        if (compact.startsWith(PREFIX)) {
            compact = compact.substring(PREFIX.length());
        }
        if (compact.length() != RANDOM_LENGTH + 1) {
            return Optional.empty();
        }
        StringBuilder body = new StringBuilder(compact.length());
        for (char c : compact.toCharArray()) {
            char mapped = switch (c) {
                case 'O' -> '0';
                case 'I', 'L' -> '1';
                default -> c;
            };
            if (ALPHABET.indexOf(mapped) < 0) {
                return Optional.empty();
            }
            body.append(mapped);
        }
        return checksumHolds(body) ? Optional.of(format(body)) : Optional.empty();
    }

    /** Luhn mod N: double every second value from the right, fold each sum into base N. */
    static char checkCharacter(CharSequence payload) {
        int factor = 2;
        int sum = 0;
        for (int i = payload.length() - 1; i >= 0; i--) {
            int addend = factor * ALPHABET.indexOf(payload.charAt(i));
            factor = factor == 2 ? 1 : 2;
            sum += addend / BASE + addend % BASE;
        }
        return ALPHABET.charAt((BASE - sum % BASE) % BASE);
    }

    private static boolean checksumHolds(CharSequence bodyWithCheck) {
        int last = bodyWithCheck.length() - 1;
        return checkCharacter(bodyWithCheck.subSequence(0, last)) == bodyWithCheck.charAt(last);
    }

    private static String format(CharSequence body) {
        return PREFIX + "-" + body.subSequence(0, 4) + "-" + body.subSequence(4, 8);
    }
}
