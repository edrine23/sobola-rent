package com.sobolarent.verification.application;

import com.sobolarent.verification.VerificationApi;
import com.sobolarent.verification.VerifiedIdentity;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import com.sobolarent.verification.domain.VerificationStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The {@link VerificationApi} other modules call. Every method joins the caller's transaction. */
@Component
class VerificationApiImpl implements VerificationApi {

    private final IdentityVerificationRepository verifications;

    VerificationApiImpl(IdentityVerificationRepository verifications) {
        this.verifications = verifications;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isVerified(UUID userId) {
        return verifiedIdentity(userId).isPresent();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<VerifiedIdentity> verifiedIdentity(UUID userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return verifications
                .findByUserIdAndStatus(userId, VerificationStatus.VERIFIED)
                .map(v -> new VerifiedIdentity(
                        v.getUserId(), v.getSurname(), v.getGivenNames(), v.getDateOfBirth(), v.getDecidedAt()));
    }
}
