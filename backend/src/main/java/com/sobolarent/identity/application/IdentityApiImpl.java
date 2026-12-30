package com.sobolarent.identity.application;

import com.sobolarent.identity.IdentityApi;
import com.sobolarent.identity.MemberAccount;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.UserStatus;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The {@link IdentityApi} other modules call. Every method joins the caller's transaction. */
@Component
class IdentityApiImpl implements IdentityApi {

    private final UserRepository users;

    IdentityApiImpl(UserRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MemberAccount> findAccount(UUID userId) {
        return userId == null
                ? Optional.empty()
                : users.findWithRolesById(userId).map(IdentityApiImpl::account);
    }

    @Override
    @Transactional
    public void recordVerifiedIdentity(UUID userId, String givenNames, String surname, Instant verifiedAt) {
        require(userId).recordVerifiedIdentity(givenNames, surname, verifiedAt);
    }

    @Override
    @Transactional
    public void clearVerifiedIdentity(UUID userId) {
        require(userId).clearVerifiedIdentity();
    }

    private User require(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new IllegalArgumentException("No account " + userId));
    }

    private static MemberAccount account(User user) {
        return new MemberAccount(
                user.getId(),
                user.getSobolaId(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getPhone(),
                user.getStatus() == UserStatus.ACTIVE,
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.isIdentityVerified(),
                user.isStaff());
    }
}
