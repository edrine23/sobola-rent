package com.sobolarent.verification.application;

import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** One submission in full, for staff (verification:review). Audited as {@code verification.viewed}. */
@Component
public class ViewVerification {

    private final ReviewDetails details;

    ViewVerification(ReviewDetails details) {
        this.details = details;
    }

    @Transactional
    public ReviewDetail handle(UUID id) {
        return details.of(details.load(id));
    }
}
