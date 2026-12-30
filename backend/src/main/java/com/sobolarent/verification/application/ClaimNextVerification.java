package com.sobolarent.verification.application;

import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Give me the next one": the submission this officer already holds, else the oldest free one,
 * claimed for them. Empty when the queue has nothing for them.
 */
@Component
public class ClaimNextVerification {

    private final IdentityVerificationRepository verifications;
    private final ReviewDetails details;
    private final Settings settings;
    private final CurrentUser currentUser;
    private final BusinessClock clock;

    ClaimNextVerification(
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
    public Optional<ReviewDetail> handle() {
        UUID officer = currentUser.require().id();
        Instant now = clock.now();
        Optional<IdentityVerification> held =
                verifications.findLiveClaims(officer, now).stream().findFirst();
        if (held.isPresent()) {
            return Optional.of(details.of(held.get()));
        }
        return verifications.lockNextAvailable(officer, now).map(details::load).map(verification -> {
            // The row is locked by this transaction: nobody else can take it meanwhile.
            verification.claim(officer, now, ClaimVerification.lease(settings));
            return details.of(verification);
        });
    }
}
