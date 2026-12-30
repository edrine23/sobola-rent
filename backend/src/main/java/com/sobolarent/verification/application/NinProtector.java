package com.sobolarent.verification.application;

import com.sobolarent.platform.support.AesGcmCipher;
import com.sobolarent.platform.support.Masking;
import com.sobolarent.platform.validation.NationalIds;
import com.sobolarent.verification.config.VerificationProperties;
import com.sobolarent.verification.domain.IdentityVerification;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * The only class that sees a NIN or a card number in clear.
 *
 * <ul>
 *   <li>Both are sealed with AES-256-GCM, bound to the member's id: a sealed value copied onto
 *       another person's row does not open there.
 *   <li>The NIN also gets a blind index, HMAC-SHA256 under a key DERIVED from the master key: equal
 *       NINs give equal hashes (uniqueness, duplicate checks), and the hash cannot be turned back into
 *       the NIN without the key. A plain SHA-256 would not do: there are few enough NINs to try them
 *       all.
 * </ul>
 */
@Component
public class NinProtector {

    private final AesGcmCipher cipher;
    private final byte[] indexKey;

    public NinProtector(VerificationProperties properties) {
        this.cipher = AesGcmCipher.fromBase64(properties.ninEncryptionKey());
        this.indexKey = hmac(
                Base64.getDecoder().decode(properties.ninEncryptionKey().trim()),
                "sobola.verification.nin-index.v1".getBytes(StandardCharsets.US_ASCII));
    }

    /** @param nin as typed; normalized here (trimmed, upper case) before anything else */
    public IdentityVerification.SealedNin seal(String nin, UUID userId) {
        String canonical = NationalIds.normalizeNin(nin);
        return new IdentityVerification.SealedNin(
                cipher.encrypt(canonical.getBytes(StandardCharsets.US_ASCII), context("nin", userId)),
                hash(canonical),
                Masking.nin(canonical));
    }

    /** @param cardNumber as typed; spaces removed */
    public IdentityVerification.SealedCardNumber sealCardNumber(String cardNumber, UUID userId) {
        String canonical = normalizeCardNumber(cardNumber);
        return new IdentityVerification.SealedCardNumber(
                cipher.encrypt(canonical.getBytes(StandardCharsets.US_ASCII), context("card", userId)),
                maskCardNumber(canonical));
    }

    /** Lower-case hex, 64 characters. */
    public String hash(String nin) {
        return HexFormat.of()
                .formatHex(hmac(indexKey, NationalIds.normalizeNin(nin).getBytes(StandardCharsets.US_ASCII)));
    }

    /** Only for an audited reveal, or the automated check. */
    public String openNin(IdentityVerification verification) {
        return new String(
                cipher.decrypt(verification.getNinEncrypted(), context("nin", verification.getUserId())),
                StandardCharsets.US_ASCII);
    }

    /** Only for an audited reveal, or the automated check. */
    public String openCardNumber(IdentityVerification verification) {
        return new String(
                cipher.decrypt(verification.getCardNumberEncrypted(), context("card", verification.getUserId())),
                StandardCharsets.US_ASCII);
    }

    static String normalizeCardNumber(String cardNumber) {
        return cardNumber.replaceAll("\\s+", "");
    }

    /** All but the last three digits hidden: {@code ******789}. */
    static String maskCardNumber(String cardNumber) {
        return cardNumber.length() <= 3
                ? "*".repeat(cardNumber.length())
                : "*".repeat(cardNumber.length() - 3) + cardNumber.substring(cardNumber.length() - 3);
    }

    private static byte[] context(String what, UUID userId) {
        return (what + "/" + userId).getBytes(StandardCharsets.US_ASCII);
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
