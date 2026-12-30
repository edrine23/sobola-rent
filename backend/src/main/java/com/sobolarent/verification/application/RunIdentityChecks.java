package com.sobolarent.verification.application;

import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.config.VerificationSettings;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The background job of the automated check (ADR 0004): asks the {@link IdentityChecker} about every
 * submission still PENDING and stores what it says. Each submission is read and written in its own
 * short transaction, and never while talking to the provider. A failure counts as an attempt; after
 * {@code VERIFICATION_CHECK_MAX_ATTEMPTS} the results become ERROR and the officer reviews by eye.
 *
 * <p>The officer never waits for this: a submission can be decided whatever its check says.
 */
@Slf4j
@Component
public class RunIdentityChecks {

    static final int BATCH = 20;
    static final String PROVIDER_ERROR = "The provider could not be reached or failed.";

    private final IdentityVerificationRepository verifications;
    private final IdentityChecker checker;
    private final NinProtector ninProtector;
    private final Settings settings;
    private final BusinessClock clock;
    private final TransactionTemplate transaction;

    RunIdentityChecks(
            IdentityVerificationRepository verifications,
            IdentityChecker checker,
            NinProtector ninProtector,
            Settings settings,
            BusinessClock clock,
            TransactionTemplate transaction) {
        this.verifications = verifications;
        this.checker = checker;
        this.ninProtector = ninProtector;
        this.settings = settings;
        this.clock = clock;
        this.transaction = transaction;
    }

    /** @return how many submissions got a final answer in this run */
    public int handle() {
        int finished = 0;
        try {
            List<UUID> ids = transaction.execute(status -> verifications.findNeedingCheck(Limit.of(BATCH)));
            for (UUID id : ids == null ? List.<UUID>of() : ids) {
                if (checkOne(id)) {
                    finished++;
                }
            }
            if (finished > 0) {
                log.info("Identity checks: {} finished", finished);
            }
        } catch (RuntimeException ex) {
            log.error("Identity checks failed", ex);
        }
        return finished;
    }

    /** @return true when the submission's check is final now */
    boolean checkOne(UUID id) {
        IdentityChecker.Subject subject = transaction.execute(status -> verifications
                .findById(id)
                .filter(IdentityVerification::needsCheck)
                .map(this::subject)
                .orElse(null));
        if (subject == null) {
            return false;
        }
        IdentityChecker.Outcome outcome;
        try {
            outcome = checker.check(subject);
        } catch (RuntimeException ex) {
            // Never the subject in the log: it holds the NIN in clear.
            log.warn("Identity check of {} failed: {}", id, ex.getClass().getSimpleName());
            int maxAttempts = settings.get(VerificationSettings.CHECK_MAX_ATTEMPTS);
            return Boolean.TRUE.equals(transaction.execute(status -> verifications
                    .findById(id)
                    .filter(IdentityVerification::needsCheck)
                    .map(v -> {
                        v.checkFailed(checker.provider(), PROVIDER_ERROR, maxAttempts, clock.now());
                        return !v.needsCheck();
                    })
                    .orElse(false)));
        }
        return Boolean.TRUE.equals(transaction.execute(status -> verifications
                .findById(id)
                .filter(IdentityVerification::needsCheck)
                .map(v -> {
                    v.recordCheck(
                            checker.provider(),
                            outcome.dataMatch(),
                            outcome.faceMatch(),
                            outcome.reference(),
                            truncate(outcome.detail()),
                            clock.now());
                    return !v.needsCheck();
                })
                .orElse(false)));
    }

    private IdentityChecker.Subject subject(IdentityVerification v) {
        return new IdentityChecker.Subject(
                v.getId(),
                ninProtector.openNin(v),
                ninProtector.openCardNumber(v),
                v.getSurname(),
                v.getGivenNames(),
                v.getDateOfBirth(),
                v.getSelfieFileId(),
                v.getCheckReference());
    }

    private static String truncate(String detail) {
        return detail == null || detail.length() <= 300 ? detail : detail.substring(0, 300);
    }
}
