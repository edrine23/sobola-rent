package com.sobolarent.platform.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SupportToolsTest {

    @Nested
    class UuidV7Ids {

        @Test
        void areVersion7WithTheIetfVariant() {
            UUID id = UuidV7.generate(Instant.parse("2026-12-12T10:00:00Z"));
            assertThat(id.version()).isEqualTo(7);
            assertThat(id.variant()).isEqualTo(2);
        }

        @Test
        void carryTheirCreationMillisecond() {
            Instant at = Instant.parse("2026-12-12T10:00:00.123Z");
            assertThat(UuidV7.generate(at).getMostSignificantBits() >>> 16).isEqualTo(at.toEpochMilli());
        }

        @Test
        void sortByCreationTime() {
            Instant start = Instant.parse("2026-12-12T10:00:00Z");
            List<UUID> ids = new ArrayList<>();
            for (int i = 0; i < 500; i++) {
                ids.add(UuidV7.generate(start.plusMillis(i)));
            }
            // Postgres compares uuid values as unsigned bytes; the string form sorts the same way.
            List<String> asText = ids.stream().map(UUID::toString).toList();
            assertThat(asText).isSorted();
        }

        @Test
        void areUniqueWithinOneMillisecond() {
            Instant now = Instant.parse("2026-12-12T10:00:00Z");
            HashSet<UUID> ids = new HashSet<>();
            for (int i = 0; i < 10_000; i++) {
                ids.add(UuidV7.generate(now));
            }
            assertThat(ids).hasSize(10_000);
        }
    }

    @Nested
    class Tokens {

        @Test
        void areLongRandomAndUrlSafe() {
            String token = TokenGenerator.newToken();
            assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
            assertThat(TokenGenerator.newToken()).isNotEqualTo(token);
        }

        @Test
        void hashToTheSameSha256HexEveryTime() {
            assertThat(TokenHasher.hash("abc"))
                    .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        }

        @Test
        void refuseToHashNothing() {
            assertThatThrownBy(() -> TokenHasher.hash("")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class Encryption {

        private final AesGcmCipher cipher = AesGcmCipher.fromBase64(randomKey());
        private final byte[] rowA = "row-a".getBytes(StandardCharsets.UTF_8);

        @Test
        void roundTrips() {
            byte[] sealed = cipher.encrypt(bytes("CM12345678ABCD"), rowA);
            assertThat(new String(cipher.decrypt(sealed, rowA), StandardCharsets.UTF_8))
                    .isEqualTo("CM12345678ABCD");
        }

        @Test
        void neverProducesTheSameCiphertextTwice() {
            assertThat(cipher.encrypt(bytes("same"), rowA)).isNotEqualTo(cipher.encrypt(bytes("same"), rowA));
        }

        @Test
        void detectsTampering() {
            byte[] sealed = cipher.encrypt(bytes("CM12345678ABCD"), rowA);
            sealed[sealed.length - 1] ^= 1;
            assertThatThrownBy(() -> cipher.decrypt(sealed, rowA)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void refusesACiphertextCopiedToAnotherRow() {
            byte[] sealed = cipher.encrypt(bytes("CM12345678ABCD"), rowA);
            assertThatThrownBy(() -> cipher.decrypt(sealed, bytes("row-b")))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void refusesAnotherKey() {
            byte[] sealed = cipher.encrypt(bytes("CM12345678ABCD"), rowA);
            AesGcmCipher other = AesGcmCipher.fromBase64(randomKey());
            assertThatThrownBy(() -> other.decrypt(sealed, rowA)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void needsA256BitKey() {
            String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
            assertThatThrownBy(() -> AesGcmCipher.fromBase64(shortKey))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("32-byte");
        }

        private static String randomKey() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return Base64.getEncoder().encodeToString(key);
        }

        private static byte[] bytes(String text) {
            return text.getBytes(StandardCharsets.UTF_8);
        }
    }

    @Nested
    class Masks {

        @Test
        void hidePersonalData() {
            assertThat(Masking.email("john.doe@example.com")).isEqualTo("j***@example.com");
            assertThat(Masking.phone("+256771234567")).isEqualTo("+256******567");
            assertThat(Masking.nin("CM12345678ABCD")).isEqualTo("CM**********CD");
            assertThat(Masking.secret("hunter2")).isEqualTo("***");
        }

        @Test
        void revealNothingWhenTheValueIsTooShort() {
            assertThat(Masking.email("@example.com")).isEqualTo("***");
            assertThat(Masking.phone("0771")).isEqualTo("***");
            assertThat(Masking.nin("CM12")).isEqualTo("***");
        }
    }

    @Nested
    class SequenceSpecs {

        @Test
        void acceptAWellFormedSpec() {
            assertThat(new SequenceSpec("payment_reference_seq", "PAY", 6).prefix())
                    .isEqualTo("PAY");
        }

        @Test
        void refuseBadNamesPrefixesAndWidths() {
            assertThatThrownBy(() -> new SequenceSpec("Bad-Name", "PAY", 6))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new SequenceSpec("payment_seq", "pay", 6))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new SequenceSpec("payment_seq", "PAY", 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
