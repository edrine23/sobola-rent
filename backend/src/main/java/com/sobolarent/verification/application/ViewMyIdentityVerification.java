package com.sobolarent.verification.application;

import com.sobolarent.files.FilesApi;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The member's latest submission and whether they may submit (again). */
@Component
public class ViewMyIdentityVerification {

    private final IdentityVerificationRepository verifications;
    private final FilesApi files;
    private final CurrentUser currentUser;

    ViewMyIdentityVerification(IdentityVerificationRepository verifications, FilesApi files, CurrentUser currentUser) {
        this.verifications = verifications;
        this.files = files;
        this.currentUser = currentUser;
    }

    @Transactional(readOnly = true)
    public MyVerification handle() {
        UUID me = currentUser.require().id();
        return verifications
                .findFirstByUserIdOrderBySubmittedAtDesc(me)
                .map(latest -> MyVerification.of(latest, MyVerification.canSubmitAfter(latest), files))
                .orElseGet(MyVerification::notStarted);
    }
}
