package com.sobolarent.identity.application;

import com.sobolarent.identity.IdentityApi;
import com.sobolarent.identity.MemberAccount;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.identity.domain.UserStatus;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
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
    @Transactional(readOnly = true)
    public List<MemberAccount> activeMembersAfter(UUID cursor, int limit) {
        if (limit < 1 || limit > 1000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000: " + limit);
        }
        return users.findActiveMembersAfter(Objects.requireNonNull(cursor, "cursor"), limit).stream()
                .map(user -> account(user, false))
                .toList();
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
        return account(user, user.isStaff());
    }

    private static MemberAccount account(User user, boolean staff) {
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
                staff);
    }
}
