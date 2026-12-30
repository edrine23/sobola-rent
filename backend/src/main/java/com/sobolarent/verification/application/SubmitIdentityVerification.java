package com.sobolarent.verification.application;

import com.sobolarent.files.FilePurpose;
import com.sobolarent.files.FilesApi;
import com.sobolarent.identity.IdentityApi;
import com.sobolarent.identity.MemberAccount;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.support.AdvisoryLocks;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.config.VerificationSettings;
import com.sobolarent.verification.domain.DocumentType;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import com.sobolarent.verification.domain.VerificationStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A member submits their national ID for review. In order: verified email and phone, not a staff
 * account, three different uploads, one submission at a time and not blocked, the 30-day limit, 18
 * or older. Then the NIN and card number are sealed, the NIN is flagged if already verified
 * elsewhere, and the three uploads are attached; a file that is not the member's own KYC upload
 * refuses the whole submission. When an automated checker is configured the submission waits for
 * the background job; the member never waits for a provider.
 */
@Component
public class SubmitIdentityVerification {

    static final String AUDIT_SUBMITTED = "verification.submitted";
    static final int MINIMUM_AGE = 18;
    static final int MAXIMUM_AGE = 120;
    static final Duration LIMIT_WINDOW = Duration.ofDays(30);

    /**
     * The card as printed and three uploads made with {@code purpose=KYC_DOCUMENT}.
     *
     * @param documentType null means NATIONAL_ID, the only one for now
     */
    public record Command(
            DocumentType documentType,
            String nin,
            String cardNumber,
            String surname,
            String givenNames,
            LocalDate dateOfBirth,
            UUID frontFileId,
            UUID backFileId,
            UUID selfieFileId) {

        @Override
        public String toString() {
            return "Command[nin=***, cardNumber=***]";
        }
    }

    private final IdentityVerificationRepository verifications;
    private final IdentityApi identity;
    private final FilesApi files;
    private final NinProtector ninProtector;
    private final IdentityChecker checker;
    private final AdvisoryLocks locks;
    private final Settings settings;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    SubmitIdentityVerification(
            IdentityVerificationRepository verifications,
            IdentityApi identity,
            FilesApi files,
            NinProtector ninProtector,
            IdentityChecker checker,
            AdvisoryLocks locks,
            Settings settings,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.verifications = verifications;
        this.identity = identity;
        this.files = files;
        this.ninProtector = ninProtector;
        this.checker = checker;
        this.locks = locks;
        this.settings = settings;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    @Transactional
    public MyVerification handle(Command command) {
        UUID me = currentUser.require().id();
        MemberAccount account = identity.findAccount(me)
                .orElseThrow(() -> new IllegalStateException("The signed-in account " + me + " does not exist"));
        requireEligible(account);
        // Not Set.of: it refuses duplicates, which are exactly what this looks for.
        if (new HashSet<>(List.of(command.frontFileId(), command.backFileId(), command.selfieFileId())).size() != 3) {
            throw new ApiException.BusinessRuleViolation(
                    VerificationErrorCode.VERIFICATION_FILES_NOT_DISTINCT,
                    "The front, the back and the selfie must be three different uploads.");
        }

        // Two submits at once (a double tap) would both pass the checks below: one at a time per person.
        locks.lock("verification.submit:" + me);
        Instant now = clock.now();
        requireMaySubmit(me, now);
        requireAdult(command.dateOfBirth());

        IdentityVerification.SealedNin nin = ninProtector.seal(command.nin(), me);
        UUID duplicateOf = verifications
                .findVerifiedOwner(nin.hash())
                .filter(owner -> !owner.equals(me))
                .orElse(null);
        IdentityVerification verification = verifications.save(new IdentityVerification(
                UuidV7.generate(now),
                me,
                command.documentType() == null ? DocumentType.NATIONAL_ID : command.documentType(),
                nin,
                ninProtector.sealCardNumber(command.cardNumber(), me),
                new IdentityVerification.CardDetails(
                        clean(command.surname()), clean(command.givenNames()), command.dateOfBirth()),
                new IdentityVerification.Photos(command.frontFileId(), command.backFileId(), command.selfieFileId()),
                duplicateOf,
                checker.enabled(),
                now));
        for (UUID fileId : verification.fileIds()) {
            files.attach(fileId, me, FilePurpose.KYC_DOCUMENT, IdentityVerification.RECORD_TYPE, verification.getId());
        }
        auditTrail.record(
                currentUser.actor(),
                AUDIT_SUBMITTED,
                IdentityVerification.RECORD_TYPE,
                verification.getId().toString(),
                Map.of("possibleDuplicate", duplicateOf != null, "checked", checker.enabled()));
        return MyVerification.of(verification, false, files);
    }

    private static void requireEligible(MemberAccount account) {
        if (!account.emailVerified()) {
            throw new ApiException.Forbidden(
                    VerificationErrorCode.EMAIL_NOT_VERIFIED, "Verify your email address before your identity.");
        }
        if (!account.phoneVerified()) {
            throw new ApiException.Forbidden(
                    VerificationErrorCode.PHONE_NOT_VERIFIED, "Verify your phone number before your identity.");
        }
        if (account.staff()) {
            throw new ApiException.BusinessRuleViolation(
                    VerificationErrorCode.STAFF_ACCOUNT_NOT_ELIGIBLE, "Staff accounts are not verified as members.");
        }
    }

    private void requireMaySubmit(UUID me, Instant now) {
        if (verifications.findByUserIdAndStatus(me, VerificationStatus.VERIFIED).isPresent()) {
            throw new ApiException.Conflict(
                    VerificationErrorCode.IDENTITY_ALREADY_VERIFIED, "Your identity is already verified.");
        }
        if (verifications.existsByUserIdAndStatusIn(
                me, List.of(VerificationStatus.SUBMITTED, VerificationStatus.IN_REVIEW))) {
            throw new ApiException.Conflict(
                    VerificationErrorCode.VERIFICATION_ALREADY_OPEN,
                    "Your identity verification is already waiting for review.");
        }
        verifications
                .findFirstByUserIdOrderBySubmittedAtDesc(me)
                .filter(latest -> !latest.allowsResubmission())
                .ifPresent(latest -> {
                    throw new ApiException.BusinessRuleViolation(
                            VerificationErrorCode.VERIFICATION_BLOCKED,
                            "Please contact Sobola Rent support to verify your identity.");
                });
        Instant windowStart = now.minus(LIMIT_WINDOW);
        int limit = settings.get(VerificationSettings.SUBMISSIONS_PER_30_DAYS);
        if (verifications.countByUserIdAndSubmittedAtAfter(me, windowStart) >= limit) {
            Duration wait = verifications
                    .findFirstByUserIdAndSubmittedAtAfterOrderBySubmittedAtAsc(me, windowStart)
                    .map(oldest -> Duration.between(now, oldest.getSubmittedAt().plus(LIMIT_WINDOW)))
                    .orElse(LIMIT_WINDOW);
            throw new ApiException.RateLimited(
                    VerificationErrorCode.VERIFICATION_SUBMISSION_LIMIT,
                    "Too many identity verification attempts. Try again later or contact support.",
                    wait);
        }
    }

    private void requireAdult(LocalDate dateOfBirth) {
        LocalDate today = clock.today();
        if (!dateOfBirth.isBefore(today) || Period.between(dateOfBirth, today).getYears() > MAXIMUM_AGE) {
            throw new ApiException.BusinessRuleViolation(
                    VerificationErrorCode.DATE_OF_BIRTH_INVALID, "The date of birth is not valid.");
        }
        if (Period.between(dateOfBirth, today).getYears() < MINIMUM_AGE) {
            throw new ApiException.BusinessRuleViolation(
                    VerificationErrorCode.UNDERAGE,
                    "You must be at least " + MINIMUM_AGE + " years old to verify your identity.");
        }
    }

    /** Names as typed, without stray spaces. */
    static String clean(String name) {
        return name.trim().replaceAll("\\s+", " ");
    }
}
