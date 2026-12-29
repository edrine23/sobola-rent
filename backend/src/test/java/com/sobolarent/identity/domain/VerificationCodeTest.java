package com.sobolarent.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VerificationCodeTest {

    private static final Instant NOW = Instant.parse("2026-12-29T09:00:00Z");
    private static final String HASH = "a".repeat(64);
    private static final String OTHER = "b".repeat(64);

    private static VerificationCode code() {
        return new VerificationCode(
                UUID.randomUUID(),
                UUID.randomUUID(),
                VerificationPurpose.EMAIL_VERIFICATION,
                DeliveryChannel.EMAIL,
                "jane@example.com",
                HASH,
                NOW,
                Duration.ofMinutes(15));
    }

    @Test
    void theRightHashMatchesWithoutUsingATry() {
        VerificationCode code = code();
        assertThat(code.check(HASH, NOW.plusSeconds(60), 5)).isEqualTo(VerificationCode.Check.MATCH);
        assertThat(code.getAttempts()).isZero();
        assertThat(code.isLive(NOW.plusSeconds(60))).isTrue();
    }

    @Test
    void theFifthWrongGuessEndsTheCode() {
        VerificationCode code = code();
        for (int i = 1; i <= 4; i++) {
            assertThat(code.check(OTHER, NOW, 5)).isEqualTo(VerificationCode.Check.WRONG);
            assertThat(code.getEndedAt()).isNull();
        }
        assertThat(code.check(OTHER, NOW, 5)).isEqualTo(VerificationCode.Check.WRONG);
        assertThat(code.getEndReason()).isEqualTo(VerificationCode.EndReason.TOO_MANY_ATTEMPTS);
        assertThat(code.check(HASH, NOW, 5)).isEqualTo(VerificationCode.Check.DEAD);
    }

    @Test
    void aCodeIsDeadAtItsExpiry() {
        VerificationCode code = code();
        assertThat(code.check(HASH, NOW.plus(Duration.ofMinutes(15)), 5)).isEqualTo(VerificationCode.Check.DEAD);
        assertThat(code.getAttempts()).isZero();
    }

    @Test
    void theFirstEndReasonStays() {
        VerificationCode code = code();
        code.end(VerificationCode.EndReason.USED, NOW);
        code.end(VerificationCode.EndReason.REPLACED, NOW.plusSeconds(1));
        assertThat(code.getEndReason()).isEqualTo(VerificationCode.EndReason.USED);
        assertThat(code.getEndedAt()).isEqualTo(NOW);
    }

    @Test
    void aCodeVerifiesOnlyTheAddressItWasSentTo() {
        User user = new User(UUID.randomUUID(), "SBL-AAAA-BBBB", "Jane", "Akello", "jane@example.com", "+256772000001");
        assertThat(user.markVerified(DeliveryChannel.EMAIL, "old@example.com", NOW))
                .isFalse();
        assertThat(user.isEmailVerified()).isFalse();
        assertThat(user.markVerified(DeliveryChannel.SMS, "+256772000001", NOW)).isTrue();
        assertThat(user.isPhoneVerified()).isTrue();
    }
}
