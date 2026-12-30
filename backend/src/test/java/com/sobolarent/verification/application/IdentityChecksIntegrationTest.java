package com.sobolarent.verification.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import com.sobolarent.verification.config.VerificationSettings;
import com.sobolarent.verification.domain.CheckResult;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The background job of the automated check (ADR 0004) with a stand-in provider: what it is told,
 * what it stores, and how it gives up. Rows are set up directly in the database; the HTTP flow is
 * covered by {@code IdentityVerificationIntegrationTest}.
 */
class IdentityChecksIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    IdentityVerificationRepository verifications;

    @Autowired
    NinProtector ninProtector;

    @Autowired
    Settings settings;

    @Autowired
    BusinessClock clock;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    IdentityChecker configuredChecker;

    private final JdbcTemplate owner = ownerJdbc();

    /** A provider stand-in that records what it was asked and answers with {@code answer}. */
    private static final class StubChecker implements IdentityChecker {

        final List<Subject> asked = new ArrayList<>();
        Function<Subject, Outcome> answer;

        StubChecker(Function<Subject, Outcome> answer) {
            this.answer = answer;
        }

        @Override
        public String provider() {
            return "STUB";
        }

        @Override
        public boolean enabled() {
            return true;
        }

        @Override
        public Outcome check(Subject subject) {
            asked.add(subject);
            return answer.apply(subject);
        }
    }

    private RunIdentityChecks job(IdentityChecker checker) {
        return new RunIdentityChecks(verifications, checker, ninProtector, settings, clock, transaction);
    }

    /** A member's submission waiting for a check, with three uploads stood in by rows. */
    private UUID pendingSubmission(String nin) {
        UUID userId = UUID.randomUUID();
        owner.update(
                """
                INSERT INTO sobola_rent.user_account (id, sobola_id, first_name, last_name, email, status)
                VALUES (?, ?, 'Jane', 'Okello', ?, 'ACTIVE')""",
                userId,
                "SBL-" + userId.toString().substring(0, 4).toUpperCase() + "-"
                        + userId.toString().substring(4, 8).toUpperCase(),
                userId + "@example.com");
        UUID[] files = new UUID[3];
        for (int i = 0; i < 3; i++) {
            files[i] = UUID.randomUUID();
            owner.update("""
                    INSERT INTO sobola_rent.stored_file (id, owner_user_id, purpose, status, content_type,
                        stored_bytes, sha256, has_thumbnail, store, storage_key, sealed, created_at, updated_at)
                    VALUES (?, ?, 'KYC_DOCUMENT', 'READY', 'application/pdf', 100, ?, false, 'LOCAL', ?, true,
                        now(), now())""", files[i], userId, "a".repeat(64), "test/" + files[i]);
        }
        IdentityVerification verification = new IdentityVerification(
                UUID.randomUUID(),
                userId,
                com.sobolarent.verification.domain.DocumentType.NATIONAL_ID,
                ninProtector.seal(nin, userId),
                ninProtector.sealCardNumber("012345678", userId),
                new IdentityVerification.CardDetails("OKELLO", "Jane Mary", LocalDate.of(1995, 3, 14)),
                new IdentityVerification.Photos(files[0], files[1], files[2]),
                null,
                true,
                clock.now());
        transaction.executeWithoutResult(status -> verifications.save(verification));
        return verification.getId();
    }

    private IdentityVerification reload(UUID id) {
        return transaction.execute(status -> verifications.findById(id).orElseThrow());
    }

    @Test
    void theDefaultIsManualReviewOnly() {
        assertThat(configuredChecker.enabled()).isFalse();
        assertThat(configuredChecker.provider()).isEqualTo("MANUAL");
    }

    @Test
    void theProviderGetsTheNumbersInClearAndItsAnswerIsStored() {
        String nin = "CM"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        UUID id = pendingSubmission(nin);
        StubChecker checker =
                new StubChecker(subject -> subject.verificationId().equals(id)
                        ? new IdentityChecker.Outcome(CheckResult.MATCH, CheckResult.MISMATCH, "req-42", "Card valid")
                        : new IdentityChecker.Outcome(CheckResult.NOT_CHECKED, CheckResult.NOT_CHECKED, null, null));

        job(checker).handle();

        IdentityChecker.Subject asked = checker.asked.stream()
                .filter(subject -> subject.verificationId().equals(id))
                .findFirst()
                .orElseThrow();
        assertThat(asked.nin()).isEqualTo(nin);
        assertThat(asked.cardNumber()).isEqualTo("012345678");
        assertThat(asked.givenNames()).isEqualTo("Jane Mary");
        assertThat(asked.reference()).isNull();
        assertThat(asked.toString()).doesNotContain(nin);

        IdentityVerification checked = reload(id);
        assertThat(checked.getDataMatch()).isEqualTo(CheckResult.MATCH);
        assertThat(checked.getFaceMatch()).isEqualTo(CheckResult.MISMATCH);
        assertThat(checked.getCheckProvider()).isEqualTo("STUB");
        assertThat(checked.getCheckReference()).isEqualTo("req-42");
        assertThat(checked.getCheckDetail()).isEqualTo("Card valid");
        assertThat(checked.getCheckedAt()).isNotNull();

        // Final: never asked again.
        checker.asked.clear();
        job(checker).handle();
        assertThat(checker.asked).noneMatch(subject -> subject.verificationId().equals(id));
    }

    @Test
    void aPendingAnswerIsAskedAgainWithTheProvidersReference() {
        UUID id = pendingSubmission("CM"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
        StubChecker checker = new StubChecker(subject -> subject.reference() == null
                ? new IdentityChecker.Outcome(
                        CheckResult.PENDING, CheckResult.PENDING, "req-" + subject.verificationId(), null)
                : new IdentityChecker.Outcome(CheckResult.MATCH, CheckResult.MATCH, null, "Matched"));

        job(checker).handle();
        assertThat(reload(id).needsCheck()).isTrue();

        job(checker).handle();
        IdentityVerification checked = reload(id);
        assertThat(checked.getDataMatch()).isEqualTo(CheckResult.MATCH);
        assertThat(checked.getFaceMatch()).isEqualTo(CheckResult.MATCH);
        assertThat(checked.getCheckReference()).isEqualTo("req-" + id);
        assertThat(checked.getCheckAttempts()).isEqualTo(2);
    }

    @Test
    void aProviderThatKeepsFailingEndsInError() {
        UUID id = pendingSubmission("CM"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
        StubChecker checker = new StubChecker(subject -> {
            throw new IllegalStateException("provider down for " + subject.nin());
        });
        settings.set(VerificationSettings.CHECK_MAX_ATTEMPTS, 2, Actor.system());
        try {
            job(checker).handle();
            assertThat(reload(id).needsCheck()).isTrue();
            assertThat(reload(id).getCheckAttempts()).isEqualTo(1);

            job(checker).handle();
            IdentityVerification failed = reload(id);
            assertThat(failed.getDataMatch()).isEqualTo(CheckResult.ERROR);
            assertThat(failed.getFaceMatch()).isEqualTo(CheckResult.ERROR);
            assertThat(failed.getCheckDetail()).isEqualTo(RunIdentityChecks.PROVIDER_ERROR);
        } finally {
            settings.reset(VerificationSettings.CHECK_MAX_ATTEMPTS, Actor.system());
        }
    }
}
