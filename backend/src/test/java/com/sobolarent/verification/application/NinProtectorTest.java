package com.sobolarent.verification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.verification.config.VerificationProperties;
import com.sobolarent.verification.domain.DocumentType;
import com.sobolarent.verification.domain.IdentityVerification;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Sealed, indexed, masked; and the index is keyed, not a plain hash. */
class NinProtectorTest {

    private static final String KEY = "dGVzdC1vbmx5LW5pbi1lbmNyeXB0aW9uLWtleS0zMmI=";
    private static final String OTHER_KEY = "b3RoZXItbmluLWVuY3J5cHRpb24ta2V5LTMyYnl0ZXM=";

    private final NinProtector protector = new NinProtector(new VerificationProperties(KEY));

    @Test
    void theSameNinGivesTheSameIndexHoweverItIsTyped() {
        assertThat(protector.hash(" cm1234567890ab "))
                .isEqualTo(protector.hash("CM1234567890AB"))
                .hasSize(64);
        assertThat(protector.hash("CM1234567890AB")).isNotEqualTo(protector.hash("CM1234567890AC"));
    }

    @Test
    void theIndexDependsOnTheKey() {
        NinProtector other = new NinProtector(new VerificationProperties(OTHER_KEY));
        assertThat(other.hash("CM1234567890AB")).isNotEqualTo(protector.hash("CM1234567890AB"));
    }

    @Test
    void sealedNumbersOpenOnlyForThePersonTheyWereSealedFor() {
        UUID owner = UUID.randomUUID();
        IdentityVerification.SealedNin nin = protector.seal("cm1234567890ab", owner);
        IdentityVerification.SealedCardNumber card = protector.sealCardNumber("012 345 678", owner);

        assertThat(nin.masked()).isEqualTo("CM**********AB");
        assertThat(card.masked()).isEqualTo("******678");
        assertThat(new String(nin.encrypted(), StandardCharsets.ISO_8859_1)).doesNotContain("CM1234567890AB");
        assertThat(new String(card.encrypted(), StandardCharsets.ISO_8859_1)).doesNotContain("012345678");
        assertThat(protector.openNin(row(owner, nin, card))).isEqualTo("CM1234567890AB");
        assertThat(protector.openCardNumber(row(owner, nin, card))).isEqualTo("012345678");
        assertThatThrownBy(() -> protector.openNin(row(UUID.randomUUID(), nin, card)))
                .isInstanceOf(IllegalArgumentException.class);
        // The NIN and the card number are sealed apart: one cannot stand in for the other.
        IdentityVerification swapped = row(
                owner,
                new IdentityVerification.SealedNin(card.encrypted(), nin.hash(), nin.masked()),
                new IdentityVerification.SealedCardNumber(nin.encrypted(), card.masked()));
        assertThatThrownBy(() -> protector.openNin(swapped)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMissingOrShortKeyStopsTheApplication() {
        assertThatThrownBy(() -> new VerificationProperties(null)).hasMessageContaining("NIN_ENCRYPTION_KEY");
        assertThatThrownBy(() -> new VerificationProperties("c2hvcnQ=")).hasMessageContaining("NIN_ENCRYPTION_KEY");
        assertThat(new VerificationProperties(KEY).toString()).doesNotContain(KEY);
    }

    private static IdentityVerification row(
            UUID userId, IdentityVerification.SealedNin nin, IdentityVerification.SealedCardNumber card) {
        return new IdentityVerification(
                UUID.randomUUID(),
                userId,
                DocumentType.NATIONAL_ID,
                nin,
                card,
                new IdentityVerification.CardDetails("OKELLO", "Jane", LocalDate.of(1990, 1, 1)),
                new IdentityVerification.Photos(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
                null,
                false,
                Instant.parse("2026-12-30T09:00:00Z"));
    }
}
