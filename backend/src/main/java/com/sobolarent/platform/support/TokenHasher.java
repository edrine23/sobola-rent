package com.sobolarent.platform.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * SHA-256 of a token, as 64 lower-case hex characters: what the database stores and what lookups
 * use. A stolen database copy then contains no usable tokens.
 *
 * <p>Why plain SHA-256 when passwords need bcrypt: bcrypt is slow on purpose because people pick
 * guessable passwords. Our tokens are 256 random bits that nobody can guess however fast the hash
 * is, so a fast hash is enough and keeps every refresh request cheap.
 */
public final class TokenHasher {

    private TokenHasher() {}

    public static String hash(String token) {
        if (token == null || token.isEmpty()) {
            throw new IllegalArgumentException("token must not be empty");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", ex);
        }
    }
}
