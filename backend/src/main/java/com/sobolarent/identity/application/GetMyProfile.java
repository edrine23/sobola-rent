package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.CurrentUser;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The signed-in user's own profile, roles and permissions. */
@Component
public class GetMyProfile {

    private final UserRepository users;
    private final CurrentUser currentUser;

    GetMyProfile(UserRepository users, CurrentUser currentUser) {
        this.users = users;
        this.currentUser = currentUser;
    }

    @Transactional(readOnly = true)
    public MyProfile handle() {
        AuthenticatedUser me = currentUser.require();
        return users.findWithRolesById(me.id())
                .map(user -> new MyProfile(AccountSummary.of(user), user.permissions(), me.mustChangePassword()))
                .orElseThrow(() -> new ApiException.NotFound(CommonErrorCode.NOT_FOUND, "Account not found."));
    }
}
