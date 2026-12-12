package com.sobolarent.platform.support;

/**
 * Hides personal data in logs, audit details and responses. Never log tokens, passwords, full NINs
 * or full phone numbers: pass them through here first.
 */
public final class Masking {

    private Masking() {}

    /** {@code john.doe@example.com} becomes {@code j***@example.com}. */
    public static String email(String email) {
        if (email == null || email.isBlank()) {
            return email;
        }
        int at = email.indexOf('@');
        if (at < 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    /** {@code +256771234567} becomes {@code +256******567}: the first 4 and last 3 characters. */
    public static String phone(String phone) {
        if (phone == null || phone.isBlank()) {
            return phone;
        }
        if (phone.length() <= 7) {
            return "***";
        }
        return phone.substring(0, 4) + "*".repeat(phone.length() - 7) + phone.substring(phone.length() - 3);
    }

    /** {@code CM12345678ABCD} becomes {@code CM**********CD}: the first and last 2 characters. */
    public static String nin(String nin) {
        if (nin == null || nin.isBlank()) {
            return nin;
        }
        if (nin.length() <= 4) {
            return "***";
        }
        return nin.substring(0, 2) + "*".repeat(nin.length() - 4) + nin.substring(nin.length() - 2);
    }

    /** For anything secret: reveals nothing, not even the length. */
    public static String secret(String value) {
        return value == null ? null : "***";
    }
}
