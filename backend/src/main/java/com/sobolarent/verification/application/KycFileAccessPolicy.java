package com.sobolarent.verification.application;

import com.sobolarent.files.FileAccessPolicy;
import com.sobolarent.files.FilePurpose;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.verification.domain.IdentityVerification;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Identity documents: besides the member and staff with {@code file:read-sensitive}, the officer
 * holding the claim on that submission may open its photos while the claim lasts (need to know).
 * That is how a reviewer without {@code file:read-sensitive} (a platform admin) can still decide. The
 * files module audits every such view.
 */
@Component
class KycFileAccessPolicy implements FileAccessPolicy {

    private final IdentityVerificationRepository verifications;
    private final BusinessClock clock;

    KycFileAccessPolicy(IdentityVerificationRepository verifications, BusinessClock clock) {
        this.verifications = verifications;
        this.clock = clock;
    }

    @Override
    public FilePurpose purpose() {
        return FilePurpose.KYC_DOCUMENT;
    }

    @Override
    public boolean canRead(UUID viewerId, FileRef file) {
        if (!IdentityVerification.RECORD_TYPE.equals(file.recordType()) || file.recordId() == null) {
            return false;
        }
        return verifications
                .findById(file.recordId())
                .filter(v -> v.fileIds().contains(file.id()))
                .map(v -> v.isClaimedBy(viewerId, clock.now()))
                .orElse(false);
    }
}
