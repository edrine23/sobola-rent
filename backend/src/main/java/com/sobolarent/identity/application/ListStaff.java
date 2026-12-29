package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.web.PageRequests;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Every staff account, one page at a time: who is staff, with which roles and in which state. */
@Component
public class ListStaff {

    static final Set<String> SORT_FIELDS = Set.of("createdAt", "lastName", "email");

    private final UserRepository users;
    private final StaffInvitations invitations;

    ListStaff(UserRepository users, StaffInvitations invitations) {
        this.users = users;
        this.invitations = invitations;
    }

    @Transactional(readOnly = true)
    public Page<AdminAccountView> handle(Integer page, Integer size, String sort) {
        // Mapped inside the transaction: the roles load lazily.
        return users.findStaff(PageRequests.of(page, size, sort, SORT_FIELDS, "createdAt"))
                .map(user -> AdminAccountView.of(user, invitations.isPending(user)));
    }
}
