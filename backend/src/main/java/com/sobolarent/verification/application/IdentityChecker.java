package com.sobolarent.verification.application;

import com.sobolarent.verification.domain.CheckResult;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An automated check of a submission against the authority (NIRA, directly or through a provider
 * such as Laboremus Streamline or Smile ID). Its answer helps the officer; it never decides alone
 * (ADR 0004).
 *
 * <p>Called by the background job ({@link RunIdentityChecks}), outside any transaction, never while
 * a member waits. Providers work asynchronously: an adapter may start a request and answer PENDING
 * with a reference, and the job calls again later with that reference.
 *
 * <p>Until a provider is chosen, {@link ManualReviewOnly} is the bean: nothing is checked and every
 * submission is reviewed by eye. An adapter replaces that bean; nothing else changes. A face match
 * will also need the selfie's bytes, which needs a new {@code FilesApi} method then.
 */
public interface IdentityChecker {

    /** Short provider name stored with the results, such as {@code STREAMLINE}. */
    String provider();

    /** False for the manual-only default: submissions are not queued for a check at all. */
    boolean enabled();

    /**
     * Check, or ask again about, one submission.
     *
     * @throws RuntimeException when the provider cannot be reached or fails: the job counts the
     *     attempt and tries again, up to {@code VERIFICATION_CHECK_MAX_ATTEMPTS}
     */
    Outcome check(Subject subject);

    /**
     * What the provider needs. The NIN and card number are in clear here: never log a Subject.
     *
     * @param reference the provider's id from an earlier PENDING answer; null on the first call
     */
    record Subject(
            UUID verificationId,
            String nin,
            String cardNumber,
            String surname,
            String givenNames,
            LocalDate dateOfBirth,
            UUID selfieFileId,
            String reference) {

        @Override
        public String toString() {
            return "Subject[" + verificationId + "]";
        }
    }

    /**
     * The provider's answer.
     *
     * @param dataMatch the typed details against the authority's record (PENDING: ask again later)
     * @param faceMatch the selfie against the authority's photo (PENDING: ask again later)
     * @param reference the provider's id for the request, kept for the next call
     * @param detail a short explanation for the officer (at most 300 characters), never personal data
     */
    record Outcome(CheckResult dataMatch, CheckResult faceMatch, String reference, String detail) {}

    /** The default: no automated check, the officer reviews every submission by eye. */
    final class ManualReviewOnly implements IdentityChecker {

        @Override
        public String provider() {
            return "MANUAL";
        }

        @Override
        public boolean enabled() {
            return false;
        }

        @Override
        public Outcome check(Subject subject) {
            return new Outcome(CheckResult.NOT_CHECKED, CheckResult.NOT_CHECKED, null, null);
        }
    }
}
