package com.sobolarent.verification.config;

import com.sobolarent.platform.support.AesGcmCipher;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.verification.*}.
 *
 * @param ninEncryptionKey 32 random bytes in Base64: seals NINs and card numbers and, through a
 *     derived key, makes the NIN's blind index. Losing it makes stored NINs unreadable and breaks
 *     duplicate detection, so it is backed up like the database.
 */
@ConfigurationProperties(prefix = "app.verification")
public record VerificationProperties(String ninEncryptionKey) {

    public VerificationProperties {
        try {
            AesGcmCipher.fromBase64(ninEncryptionKey == null ? "" : ninEncryptionKey);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("app.verification.nin-encryption-key (NIN_ENCRYPTION_KEY) must be 32 "
                    + "random bytes in Base64. Generate one: openssl rand -base64 32");
        }
    }

    @Override
    public String toString() {
        return "VerificationProperties[ninEncryptionKey=***]";
    }
}
