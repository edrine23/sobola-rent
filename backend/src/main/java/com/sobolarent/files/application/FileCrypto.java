package com.sobolarent.files.application;

import com.sobolarent.files.config.FilesProperties;
import com.sobolarent.platform.support.AesGcmCipher;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * The two secrets of the files module, both from {@code FILE_ENCRYPTION_KEY}:
 *
 * <ul>
 *   <li>sealing sensitive documents: AES-256-GCM bound to the file id and variant, so a sealed
 *       object copied under another key does not open;
 *   <li>signing private links: HMAC-SHA256 under a key DERIVED from the master key. One key, two
 *       jobs, never used directly for both.
 * </ul>
 */
@Component
class FileCrypto {

    private final AesGcmCipher cipher;
    private final byte[] linkKey;

    FileCrypto(FilesProperties properties) {
        this.cipher = AesGcmCipher.fromBase64(properties.encryptionKey());
        this.linkKey = hmac(
                Base64.getDecoder().decode(properties.encryptionKey().trim()),
                "sobola.files.link-signing.v1".getBytes(StandardCharsets.US_ASCII));
    }

    byte[] seal(byte[] plaintext, UUID fileId, String variant) {
        return cipher.encrypt(plaintext, context(fileId, variant));
    }

    byte[] open(byte[] sealed, UUID fileId, String variant) {
        return cipher.decrypt(sealed, context(fileId, variant));
    }

    /** URL-safe signature over exactly what the link grants: this file, this variant, until then. */
    String sign(UUID fileId, String variant, long expiresAtEpochSecond) {
        byte[] signature = hmac(
                linkKey, (fileId + "|" + variant + "|" + expiresAtEpochSecond).getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
    }

    /** Constant-time comparison: the time taken reveals nothing about how close a guess was. */
    boolean verify(String signature, UUID fileId, String variant, long expiresAtEpochSecond) {
        if (signature == null) {
            return false;
        }
        byte[] expected = sign(fileId, variant, expiresAtEpochSecond).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] context(UUID fileId, String variant) {
        return (fileId + "/" + variant).getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 is required by every Java runtime", ex);
        }
    }
}
