package com.sobolarent.verification.application;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.web.PageRequests;
import com.sobolarent.verification.domain.IdentityVerificationRepository;
import com.sobolarent.verification.domain.VerificationStatus;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The review queue: how much is waiting, and the list, oldest first by default (first come, first
 * served). Not audited: the list shows masked NINs and no photos.
 */
@Component
public class ViewVerificationQueue {

    static final Set<String> SORT_FIELDS = Set.of("submittedAt");

    private final IdentityVerificationRepository verifications;

    ViewVerificationQueue(IdentityVerificationRepository verifications) {
        this.verifications = verifications;
    }

    @Transactional(readOnly = true)
    public QueueSummary summary() {
        return new QueueSummary(
                verifications.countByStatus(VerificationStatus.SUBMITTED),
                verifications.countByStatus(VerificationStatus.IN_REVIEW),
                verifications.oldestOpenSubmittedAt().orElse(null));
    }

    /** @param status null or blank: the open ones (SUBMITTED and IN_REVIEW) */
    @Transactional(readOnly = true)
    public Page<ReviewItem> list(String status, Integer page, Integer size, String sort) {
        Set<VerificationStatus> statuses = status == null || status.isBlank()
                ? EnumSet.of(VerificationStatus.SUBMITTED, VerificationStatus.IN_REVIEW)
                : EnumSet.of(parse(status));
        String order = sort == null || sort.isBlank() ? "submittedAt,asc" : sort;
        return verifications
                .findByStatusIn(statuses, PageRequests.of(page, size, order, SORT_FIELDS, "submittedAt"))
                .map(ReviewItem::of);
    }

    private static VerificationStatus parse(String status) {
        try {
            return VerificationStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ApiException.BadRequest(CommonErrorCode.REQUEST_INVALID, "Unknown status '" + status + "'.");
        }
    }
}
