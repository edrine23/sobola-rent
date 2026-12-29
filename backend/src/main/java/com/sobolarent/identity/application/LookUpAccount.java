package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.LoginIdentifier;
import com.sobolarent.identity.domain.SobolaId;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.validation.PhoneNumbers;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds an account by exactly one of Sobola ID, email or phone, read the way people type them. The
 * hierarchy applies and every lookup is audited.
 */
@Component
public class LookUpAccount {

    public record Command(String sobolaId, String email, String phone) {}

    private final UserRepository users;
    private final AccountAuthority authority;
    private final StaffInvitations invitations;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;

    LookUpAccount(
            UserRepository users,
            AccountAuthority authority,
            StaffInvitations invitations,
            CurrentUser currentUser,
            AuditTrail auditTrail) {
        this.users = users;
        this.authority = authority;
        this.invitations = invitations;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public AdminAccountView handle(Command command) {
        long given = Stream.of(command.sobolaId(), command.email(), command.phone())
                .filter(value -> value != null && !value.isBlank())
                .count();
        if (given != 1) {
            throw new ApiException.BadRequest(
                    CommonErrorCode.REQUEST_INVALID, "Give exactly one of sobolaId, email or phone.");
        }
        String via;
        Optional<User> found;
        if (present(command.sobolaId())) {
            via = "sobolaId";
            // Read as typed (any case, dashes, O for 0); a failed check character is simply not found.
            found = SobolaId.normalize(command.sobolaId()).flatMap(users::findWithRolesBySobolaId);
        } else if (present(command.email())) {
            via = "email";
            found = users.findWithRolesByEmail(LoginIdentifier.normalizeEmail(command.email()));
        } else {
            via = "phone";
            if (!PhoneNumbers.isValidUganda(command.phone())) {
                throw new ApiException.BadRequest(
                        CommonErrorCode.REQUEST_INVALID, "phone is not a valid Ugandan mobile number.");
            }
            found = users.findWithRolesByPhone(PhoneNumbers.normalizeUganda(command.phone()));
        }
        User user = authority.requireManageable(
                currentUser.require().id(),
                found.orElseThrow(AccountAuthority::notFound).getId());
        auditTrail.record(
                currentUser.actor(),
                ViewAccount.AUDIT_ACTION,
                "USER",
                user.getId().toString(),
                Map.of("via", via));
        return AdminAccountView.of(user, invitations.isPending(user));
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
