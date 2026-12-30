package com.sobolarent.verification.application;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.config.VerificationSettings;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * An officer takes a submission before deciding it, so two officers never work on the same one. The
 * claim runs out after {@code VERIFICATION_CLAIM_MINUTES} and the row goes back to the queue for
 * anyone. Claiming again renews it; releasing gives it back untouched.
 */
@Component
public class ClaimVerification {

    private final IdentityVerificationRepository verifications;
    private final ReviewDetails details;
    private final Settings settings;
    private final CurrentUser currentUser;
    private final BusinessClock clock;

    ClaimVerification(
            IdentityVerificationRepository verifications,
            ReviewDetails details,
            Settings settings,
            CurrentUser currentUser,
            BusinessClock clock) {
        this.verifications = verifications;
        this.details = details;
        this.settings = settings;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional
    public ReviewDetail claim(UUID id) {
        UUID officer = currentUser.require().id();
        IdentityVerification verification = details.load(id);
        ReviewDetails.requireNotOwn(verification, officer);
        if (!verification.claim(officer, clock.now(), lease(settings))) {
            throw verification.getStatus().isOpen()
                    ? new ApiException.Conflict(
                            VerificationErrorCode.VERIFICATION_CLAIMED_BY_ANOTHER,
                            "Another officer is reviewing this submission.")
                    : new ApiException.Conflict(
                            VerificationErrorCode.VERIFICATION_STATUS_CONFLICT,
                            "This submission was already decided (" + verification.getStatus() + ").");
        }
        // Flush now: a concurrent claim of the same row fails here (version check), not after the answer.
        verifications.saveAndFlush(verification);
        return details.of(verification);
    }

    @Transactional
    public void release(UUID id) {
        UUID officer = currentUser.require().id();
        IdentityVerification verification = details.load(id);
        Instant now = clock.now();
        if (!verification.release(officer, now)) {
            throw new ApiException.Conflict(
                    VerificationErrorCode.VERIFICATION_CLAIM_REQUIRED, "You do not hold this submission.");
        }
    }

    static Duration lease(Settings settings) {
        return Duration.ofMinutes(settings.get(VerificationSettings.CLAIM_MINUTES));
    }
}
