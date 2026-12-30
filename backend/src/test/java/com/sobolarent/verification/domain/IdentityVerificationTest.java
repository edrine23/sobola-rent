package com.sobolarent.verification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The life cycle, the claim rules and the automated check's bookkeeping, without a database. */
class IdentityVerificationTest {

    private static final Instant NOW = Instant.parse("2026-12-30T09:00:00Z");
    private static final Duration LEASE = Duration.ofMinutes(30);
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    static IdentityVerification submitted(UUID userId, boolean checkWanted) {
        return new IdentityVerification(
                UUID.randomUUID(),
                userId,
                DocumentType.NATIONAL_ID,
                new IdentityVerification.SealedNin(new byte[] {1}, "0".repeat(64), "CM**********AB"),
                new IdentityVerification.SealedCardNumber(new byte[] {2}, "******678"),
                new IdentityVerification.CardDetails("OKELLO", "Jane", LocalDate.of(1990, 1, 1)),
                new IdentityVerification.Photos(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
                null,
                checkWanted,
                NOW);
    }

    private static IdentityVerification submitted() {
        return submitted(UUID.randomUUID(), false);
    }

    @Test
    void aClaimIsExclusiveUntilItRunsOut() {
        IdentityVerification v = submitted();

        assertThat(v.claim(alice, NOW, LEASE)).isTrue();
        assertThat(v.getStatus()).isEqualTo(VerificationStatus.IN_REVIEW);
        assertThat(v.claim(bob, NOW.plusSeconds(60), LEASE)).isFalse();
        assertThat(v.claim(alice, NOW.plusSeconds(60), LEASE)).isTrue(); // renew
        assertThat(v.claim(bob, NOW.plus(LEASE).plusSeconds(61), LEASE)).isTrue();
        assertThat(v.isClaimedBy(alice, NOW.plus(LEASE).plusSeconds(61))).isFalse();
    }

    @Test
    void onlyTheOfficerHoldingALiveClaimDecides() {
        IdentityVerification v = submitted();
        assertThat(v.approve(alice, NOW, null)).isFalse();

        v.claim(alice, NOW, LEASE);
        assertThat(v.approve(bob, NOW, null)).isFalse();
        assertThat(v.approve(alice, NOW.plus(LEASE), null)).isFalse(); // ran out
        assertThat(v.approve(alice, NOW.plusSeconds(10), "ok")).isTrue();
        assertThat(v.getStatus()).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(v.getClaimedBy()).isNull();
        assertThat(v.claim(bob, NOW, LEASE)).isFalse();
    }

    @Test
    void resubmissionIsOpenAfterOrdinaryRejectionsOnly() {
        IdentityVerification blurry = submitted();
        blurry.claim(alice, NOW, LEASE);
        blurry.reject(alice, NOW, RejectionReason.BLURRY_DOCUMENT, null);
        assertThat(blurry.allowsResubmission()).isTrue();

        IdentityVerification fraud = submitted();
        fraud.claim(alice, NOW, LEASE);
        fraud.reject(alice, NOW, RejectionReason.SUSPECTED_FRAUD, null);
        assertThat(fraud.allowsResubmission()).isFalse();

        IdentityVerification verified = submitted();
        verified.claim(alice, NOW, LEASE);
        verified.approve(alice, NOW, null);
        assertThat(verified.revoke(bob, NOW, "forged")).isTrue();
        assertThat(verified.revoke(bob, NOW, "again")).isFalse();
        assertThat(verified.allowsResubmission()).isFalse();
    }

    @Test
    void releaseReturnsItToTheQueue() {
        IdentityVerification v = submitted();
        v.claim(alice, NOW, LEASE);
        assertThat(v.release(bob, NOW)).isFalse();
        assertThat(v.release(alice, NOW)).isTrue();
        assertThat(v.getStatus()).isEqualTo(VerificationStatus.SUBMITTED);
        assertThat(v.getClaimedUntil()).isNull();
    }

    @Test
    void withoutACheckerNothingWaitsForACheck() {
        IdentityVerification v = submitted();
        assertThat(v.getDataMatch()).isEqualTo(CheckResult.NOT_CHECKED);
        assertThat(v.getFaceMatch()).isEqualTo(CheckResult.NOT_CHECKED);
        assertThat(v.needsCheck()).isFalse();
    }

    @Test
    void aPendingAnswerKeepsTheReferenceForTheNextAttempt() {
        IdentityVerification v = submitted(UUID.randomUUID(), true);
        assertThat(v.needsCheck()).isTrue();

        v.recordCheck("TEST", CheckResult.PENDING, CheckResult.PENDING, "req-1", null, NOW);
        assertThat(v.needsCheck()).isTrue();
        assertThat(v.getCheckReference()).isEqualTo("req-1");
        assertThat(v.getCheckedAt()).isNull();

        v.recordCheck("TEST", CheckResult.MATCH, CheckResult.MISMATCH, null, "Selfie differs", NOW.plusSeconds(60));
        assertThat(v.needsCheck()).isFalse();
        assertThat(v.getCheckReference()).isEqualTo("req-1");
        assertThat(v.getCheckAttempts()).isEqualTo(2);
        assertThat(v.getCheckedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void repeatedFailuresEndInErrorAndLeaveTheDecisionToTheOfficer() {
        IdentityVerification v = submitted(UUID.randomUUID(), true);
        // Every ask counts as an attempt, answered or failed: here 1 answer, then failures up to 4.
        v.recordCheck("TEST", CheckResult.MATCH, CheckResult.PENDING, "req-1", null, NOW);

        v.checkFailed("TEST", "down", 4, NOW);
        v.checkFailed("TEST", "down", 4, NOW);
        assertThat(v.needsCheck()).isTrue();
        v.checkFailed("TEST", "down", 4, NOW);

        assertThat(v.needsCheck()).isFalse();
        assertThat(v.getDataMatch()).isEqualTo(CheckResult.MATCH); // a final answer is kept
        assertThat(v.getFaceMatch()).isEqualTo(CheckResult.ERROR);
        assertThat(v.claim(alice, NOW, LEASE)).isTrue();
        assertThat(v.approve(alice, NOW, null)).isTrue();
    }
}
