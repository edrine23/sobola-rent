package com.sobolarent.files.config;

import com.sobolarent.platform.support.AesGcmCipher;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.files.*}.
 *
 * @param encryptionKey 32 random bytes in Base64: seals sensitive documents and, through a derived
 *     key, signs private links
 * @param linkTtl how long a private link works
 */
@ConfigurationProperties(prefix = "app.files")
public record FilesProperties(String encryptionKey, Duration linkTtl) {

    public FilesProperties {
        try {
            AesGcmCipher.fromBase64(encryptionKey == null ? "" : encryptionKey);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("app.files.encryption-key (FILE_ENCRYPTION_KEY) must be 32 random "
                    + "bytes in Base64. Generate one: openssl rand -base64 32");
        }
        linkTtl = linkTtl == null ? Duration.ofMinutes(5) : linkTtl;
        if (linkTtl.compareTo(Duration.ofSeconds(30)) < 0 || linkTtl.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("app.files.link-ttl must be between 30s and 1h");
        }
    }

    @Override
    public String toString() {
        return "FilesProperties[encryptionKey=***, linkTtl=" + linkTtl + "]";
    }
}
