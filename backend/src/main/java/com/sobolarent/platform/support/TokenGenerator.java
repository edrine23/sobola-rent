package com.sobolarent.platform.support;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Secrets handed to clients: refresh tokens, password-reset and email-verification links.
 *
 * <p>32 random bytes (256 bits), URL-safe Base64 without padding (43 characters). Store only
 * {@link TokenHasher#hash(String)} of the value, never the value itself.
 */
public final class TokenGenerator {

    public static final int TOKEN_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private TokenGenerator() {}

    public static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }
}
