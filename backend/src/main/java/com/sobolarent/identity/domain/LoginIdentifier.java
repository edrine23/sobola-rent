package com.sobolarent.identity.domain;

import com.sobolarent.platform.validation.PhoneNumbers;
import java.util.Locale;

/**
 * What a user typed into the "email or phone" box, in its stored spelling: lower-case trimmed
 * email, or a {@code +256} phone number.
 */
public sealed interface LoginIdentifier {

    record Email(String value) implements LoginIdentifier {}

    record Phone(String value) implements LoginIdentifier {}

    /** Neither a plausible email nor a valid Ugandan mobile number; matches no account. */
    record Unusable() implements LoginIdentifier {}

    static LoginIdentifier parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new Unusable();
        }
        String trimmed = raw.trim();
        if (trimmed.indexOf('@') > 0) {
            return new Email(normalizeEmail(trimmed));
        }
        return PhoneNumbers.isValidUganda(trimmed) ? new Phone(PhoneNumbers.normalizeUganda(trimmed)) : new Unusable();
    }

    /** Emails compare case-insensitively everywhere, so they are stored lower-case. */
    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
