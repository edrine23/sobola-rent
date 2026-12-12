package com.sobolarent.platform.support;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM for data the application must read back later: national ID numbers, message bodies,
 * sealed files. (Passwords and tokens are only ever compared, so they are hashed instead.)
 *
 * <p>Format: {@code [version, 1 byte][nonce, 12 bytes][ciphertext + 16-byte tag]}. The version byte
 * leaves room for key rotation. GCM also detects tampering: a modified ciphertext fails to decrypt
 * instead of yielding garbage. The {@code associatedData} (for example the row id) is checked but
 * not stored, so a ciphertext copied into another row does not decrypt there.
 */
public final class AesGcmCipher {

    private static final byte VERSION = 1;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    private AesGcmCipher(byte[] key) {
        if (key.length != 32) {
            throw new IllegalArgumentException("AES-256 needs a 32-byte key, got " + key.length);
        }
        this.key = new SecretKeySpec(key, "AES");
    }

    /** @param base64Key 32 random bytes in Base64, made with {@code openssl rand -base64 32} */
    public static AesGcmCipher fromBase64(String base64Key) {
        Objects.requireNonNull(base64Key, "base64Key");
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("The key is not valid Base64");
        }
        try {
            return new AesGcmCipher(key);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    public byte[] encrypt(byte[] plaintext, byte[] associatedData) {
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(associatedData);
            byte[] sealed = cipher.doFinal(plaintext);
            return ByteBuffer.allocate(1 + NONCE_BYTES + sealed.length)
                    .put(VERSION)
                    .put(nonce)
                    .put(sealed)
                    .array();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("AES-GCM is required by every Java runtime", ex);
        }
    }

    /** @throws IllegalArgumentException if the data was modified, or sealed with another key or context */
    public byte[] decrypt(byte[] sealed, byte[] associatedData) {
        if (sealed == null || sealed.length < 1 + NONCE_BYTES + TAG_BITS / 8 || sealed[0] != VERSION) {
            throw new IllegalArgumentException("Not an encrypted payload of a known version");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, sealed, 1, NONCE_BYTES));
            cipher.updateAAD(associatedData);
            return cipher.doFinal(sealed, 1 + NONCE_BYTES, sealed.length - 1 - NONCE_BYTES);
        } catch (AEADBadTagException ex) {
            throw new IllegalArgumentException("The payload was modified, or sealed with another key or context");
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("AES-GCM is required by every Java runtime", ex);
        }
    }
}
