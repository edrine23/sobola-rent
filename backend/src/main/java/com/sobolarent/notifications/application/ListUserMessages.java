package com.sobolarent.notifications.application;

import com.sobolarent.notifications.persistence.OutboxStore;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.AuthenticatedUserLoader;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.security.StaffHierarchy;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * For the "I never got the code" call: which messages went to an account and how delivery went.
 * Metadata only, the recipient masked, never the subject or body.
 *
 * <p>A staff action: the hierarchy applies (only accounts below your own level, never your own),
 * with both levels read fresh from the database, and every look is audited.
 */
@Component
public class ListUserMessages {

    public static final String AUDIT_ACTION = "notification.log_viewed";

    private final OutboxStore store;
    private final AuthenticatedUserLoader users;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    ListUserMessages(OutboxStore store, AuthenticatedUserLoader users, CurrentUser currentUser, AuditTrail auditTrail) {
        this.store = store;
        this.users = users;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    /** @param pageable sorted by {@code createdAt} only */
    @Transactional
    public Page<OutboxStore.Entry> handle(UUID userId, Pageable pageable) {
        UUID actorId = currentUser.require().id();
        AuthenticatedUser actor = users.load(actorId)
                .orElseThrow(() -> new ApiException.Unauthenticated(
                        CommonErrorCode.UNAUTHENTICATED, "Your account no longer exists."));
        AuthenticatedUser target = users.load(userId)
                .orElseThrow(() ->
                        new ApiException.NotFound(NotificationsErrorCode.USER_NOT_FOUND, "No account has this id."));
        StaffHierarchy.requireCanActOn(actor.id(), actor.staffLevel(), target.id(), target.staffLevel());

        Sort.Order order = pageable.getSort().getOrderFor("createdAt");
        boolean ascending = order != null && order.isAscending();
        List<OutboxStore.Entry> entries =
                store.findByUser(userId, ascending, pageable.getPageSize(), pageable.getOffset());
        long total = store.countByUser(userId);
        auditTrail.record(
                currentUser.actor(),
                AUDIT_ACTION,
                "USER",
                userId.toString(),
                Map.of("page", pageable.getPageNumber(), "size", pageable.getPageSize()));
        return new PageImpl<>(entries, pageable, total);
    }
}
